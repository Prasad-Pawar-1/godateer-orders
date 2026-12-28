package com.godateer.godateer_orders.customer;

import java.time.Duration;
import java.time.Instant;
import com.godateer.godateer_orders.observability.BusinessEvents;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/auth")
class CustomerAuthController {
    private static final String REFRESH_COOKIE = "godateer_refresh";
    private static final String EXPECTED_ACCOUNT = "X-Expected-Account";
    private static final RegistrationResponse ACCEPTED =
            new RegistrationResponse("If registration can proceed, you will receive a verification email.");

    private static final RegistrationResponse RESEND_ACCEPTED =
            new RegistrationResponse("If email verification can proceed, you will receive a verification email.");

    private final VerificationResendRequests resendRequests;
    private final CustomerRegistrationService registration;
    private final EmailVerificationService verification;
    private final CustomerLoginService login;
    private final CustomerRefreshService sessions;
    private final boolean secureCookies;

    CustomerAuthController(CustomerRegistrationService registration, EmailVerificationService verification,
            CustomerLoginService login, CustomerRefreshService sessions, VerificationResendRequests resendRequests,
            @Value("${app.auth.cookies.secure}") boolean secureCookies) {
        this.registration = registration;
        this.resendRequests = resendRequests;
        this.verification = verification;
        this.login = login;
        this.sessions = sessions;
        this.secureCookies = secureCookies;
    }

    @PostMapping("/login")
    ResponseEntity<?> login(@RequestBody LoginRequest request,
            @CookieValue(name = REFRESH_COOKIE, required = false) String previousToken) {
        var result = login.login(textValue(request.email()), textValue(request.password()), previousToken);
        if (result.outcome() == CustomerLoginService.Outcome.INVALID_CREDENTIALS) {
            BusinessEvents.security("login_rejected");
        }
        return switch (result.outcome()) {
            case AUTHENTICATED -> sessionResponse(result.tokens());
            case INVALID_INPUT -> badRequest("Enter a valid email and password.");
            case INVALID_CREDENTIALS -> unauthorized();
        };
    }

    @GetMapping("/csrf")
    ResponseEntity<Void> csrf(CsrfToken token) {
        token.getToken(); // Resolve the deferred token so Spring Security writes XSRF-TOKEN.
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/refresh")
    ResponseEntity<?> refresh(@CookieValue(name = REFRESH_COOKIE, required = false) String token,
            @RequestHeader(name = EXPECTED_ACCOUNT, required = false) String expectedAccount) {
        var rotated = sessions.rotate(token, expectedAccount);
        return rotated.isPresent() ? sessionResponse(rotated.get()) : unauthorized();
    }

    @PostMapping("/logout")
    ResponseEntity<Void> logout(@CookieValue(name = REFRESH_COOKIE, required = false) String token,
            @RequestHeader(name = EXPECTED_ACCOUNT, required = false) String expectedAccount) {
        sessions.logout(token, expectedAccount);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, refreshCookie("", 0)).build();
    }

    private ResponseEntity<LoginResponse> sessionResponse(CustomerRefreshService.SessionTokens tokens) {
        long maxAge = Math.max(0, Duration.between(Instant.now(), tokens.expiresAt()).toSeconds());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, refreshCookie(tokens.refreshToken(), maxAge))
                .body(new LoginResponse(tokens.accessToken(), Long.toString(tokens.accountId())));
    }

    private String refreshCookie(String value, long maxAge) {
        return ResponseCookie.from(REFRESH_COOKIE, value).httpOnly(true).secure(secureCookies)
                .sameSite("Lax").path("/api/auth").maxAge(maxAge).build().toString();
    }

    @GetMapping("/me")
    AccountProfile me(@AuthenticationPrincipal AuthenticatedAccount account) {
        return new AccountProfile(account.id(), account.name(), account.email(), account.role());
    }

    private record AccountProfile(long id, String name, String email, AccountRole role) {}

    @PostMapping("/register")
    ResponseEntity<?> register(@RequestBody RegistrationRequest request) {
        return switch (registration.register(request.name(), request.email(), request.password())) {
            case REGISTERED, DUPLICATE_EMAIL -> ResponseEntity.accepted().body(ACCEPTED);
            case INVALID_INPUT -> badRequest("Enter a valid name, email and password (15–128 characters).");
        };
    }

    @PostMapping("/resend-verification")
    ResponseEntity<?> resendVerification(@RequestBody ResendRequest request) {
        return resendRequests.accept(textValue(request.email()))
                ? ResponseEntity.accepted().cacheControl(CacheControl.noStore()).body(RESEND_ACCEPTED)
                : badRequest("Enter a valid email address.");
    }

    @PostMapping("/verify-email")
    ResponseEntity<?> verify(@RequestBody VerificationRequest request) {
        return verification.verify(request.token(), request.password())
                ? ResponseEntity.noContent().build()
                : badRequest("Email verification failed. Check the link and signup password.");
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ProblemDetail> malformedRequest() {
        return badRequest("The request body must be valid JSON.");
    }

    private static ResponseEntity<ProblemDetail> badRequest(String detail) {
        return ResponseEntity.of(ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, detail)).build();
    }

    private static ResponseEntity<ProblemDetail> unauthorized() {
        return ResponseEntity.of(ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED,
                "Authentication failed.")).build();
    }

    private static String textValue(JsonNode value) {
        return value != null && value.isTextual() ? value.asText() : null;
    }

    private record LoginRequest(JsonNode email, JsonNode password) {
        @Override
        public String toString() {
            return "LoginRequest[redacted]";
        }
    }

    private record LoginResponse(String accessToken, String accountId) {
        @Override
        public String toString() {
            return "LoginResponse[redacted]";
        }
    }

    private record RegistrationRequest(String name, String email, String password) {
        @Override
        public String toString() {
            return "RegistrationRequest[redacted]";
        }
    }

    private record VerificationRequest(String token, String password) {
        @Override
        public String toString() {
            return "VerificationRequest[redacted]";
        }
    }

    private record ResendRequest(JsonNode email) {
        @Override
        public String toString() {
            return "ResendRequest[redacted]";
        }
    }

    private record RegistrationResponse(String message) {}
}
