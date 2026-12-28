package com.godateer.godateer_orders.customer;

import java.time.Duration;
import java.util.Base64;
import java.util.List;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

@Configuration(proxyBeanMethods = false)
class CustomerSecurityConfiguration {
    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    SecurityFilterChain customerSecurity(HttpSecurity http, CustomerAccountRepository accounts,
            @Value("${app.auth.cookies.secure}") boolean secureCookies) throws Exception {
        AuthenticationEntryPoint unauthorized = (request, response, failure) -> {
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            response.setStatus(401);
        };
        var csrfCookies = CookieCsrfTokenRepository.withHttpOnlyFalse();
        csrfCookies.setCookiePath("/");
        csrfCookies.setCookieCustomizer(cookie -> cookie.secure(secureCookies).sameSite("Lax"));
        var csrfHeader = new CsrfTokenRequestAttributeHandler() {
            @Override
            public String resolveCsrfTokenValue(HttpServletRequest request, CsrfToken token) {
                return request.getHeader(token.getHeaderName());
            }
        };
        var invitationAcceptance = PathPatternRequestMatcher.withDefaults()
                .matcher(HttpMethod.POST, "/api/auth/accept-admin-invitation");
        var bearerTokens = new DefaultBearerTokenResolver();

        return http
                .csrf(csrf -> csrf.csrfTokenRepository(csrfCookies).csrfTokenRequestHandler(csrfHeader)
                        .ignoringRequestMatchers("/api/auth/register", "/api/auth/verify-email",
                                "/api/auth/resend-verification"))
                .sessionManagement(sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers("/api/auth/register", "/api/auth/verify-email", "/api/auth/login",
                                "/api/auth/csrf", "/api/auth/refresh", "/api/auth/logout",
                                "/api/auth/resend-verification",
                                "/verify-email.html", "/verify-email.js",
                                "/actuator/health", "/actuator/health/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/accept-admin-invitation").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/forgot-password", "/api/auth/reset-password").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/products").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/auth/me").authenticated()
                        .requestMatchers("/api/admin/accounts/**").hasRole("SUPER_ADMIN")
                        .requestMatchers("/api/admin/**").hasAnyRole("ADMIN", "SUPER_ADMIN")
                        .requestMatchers("/api/customer/**").hasRole("CUSTOMER")
                        .anyRequest().denyAll())
                .exceptionHandling(errors -> errors.authenticationEntryPoint(unauthorized))
                .oauth2ResourceServer(resource -> resource.authenticationEntryPoint(unauthorized)
                        .bearerTokenResolver(request -> invitationAcceptance.matches(request) ? null : bearerTokens.resolve(request))
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(token -> {
                            var account = accounts.findEnabledVerifiedAccount(Long.parseLong(token.getSubject()))
                                    .filter(current -> matchesAccountVersion(token.getClaims().get("auth_version"), current))
                                    .orElseThrow(() -> new InvalidBearerTokenException("Invalid account session"));
                            return UsernamePasswordAuthenticationToken.authenticated(account, null,
                                    List.of(new SimpleGrantedAuthority("ROLE_" + account.role().name())));
                        })))
                .build();
    }

    private static boolean matchesAccountVersion(Object version, AuthenticatedAccount account) {
        if (version == null) {
            // Existing access tokens predate this claim and belong only to unchanged customer accounts.
            return account.role() == AccountRole.CUSTOMER && account.authVersion() == 0;
        }
        return (version instanceof Integer || version instanceof Long)
                && ((Number) version).longValue() == account.authVersion();
    }

    @Bean
    SecretKey customerJwtKey(@Value("${app.auth.jwt.signing-key}") String configuredKey) {
        byte[] key;
        try {
            key = Base64.getDecoder().decode(configuredKey);
        } catch (IllegalArgumentException invalidBase64) {
            throw new IllegalStateException("APP_AUTH_JWT_SIGNING_KEY must be a Base64-encoded key");
        }
        if (key.length < 32) {
            throw new IllegalStateException("APP_AUTH_JWT_SIGNING_KEY must contain at least 32 decoded bytes");
        }
        return new SecretKeySpec(key, "HmacSHA256");
    }

    @Bean
    JwtEncoder customerJwtEncoder(SecretKey customerJwtKey) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(customerJwtKey));
    }

    @Bean
    JwtDecoder customerJwtDecoder(SecretKey customerJwtKey, @Value("${app.auth.jwt.issuer}") String issuer,
            @Value("${app.auth.jwt.audience}") String audience) {
        var decoder = NimbusJwtDecoder.withSecretKey(customerJwtKey).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(Duration.ZERO),
                new JwtIssuerValidator(issuer),
                jwt -> jwt.getExpiresAt() != null && jwt.getAudience() != null
                        && jwt.getAudience().contains(audience) && validAccountId(jwt.getSubject())
                        ? OAuth2TokenValidatorResult.success()
                        : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"))));
        return decoder;
    }

    private static boolean validAccountId(String subject) {
        try {
            long id = Long.parseLong(subject);
            return id > 0 && Long.toString(id).equals(subject);
        } catch (NumberFormatException invalidId) {
            return false;
        }
    }
}
