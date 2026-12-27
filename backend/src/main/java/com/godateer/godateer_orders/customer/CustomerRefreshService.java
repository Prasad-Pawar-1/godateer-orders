package com.godateer.godateer_orders.customer;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import com.godateer.godateer_orders.observability.BusinessEvents;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class CustomerRefreshService {
    private static final Pattern TOKEN_FORMAT = Pattern.compile("[A-Za-z0-9_-]{43}");
    private final SecureRandom random = new SecureRandom();
    private final CustomerRefreshRepository sessions;
    private final CustomerAccountRepository accounts;
    private final CustomerAccessTokens accessTokens;
    private final Duration lifetime;

    record SessionTokens(String accessToken, String refreshToken, Instant expiresAt, long accountId) {
        @Override
        public String toString() {
            return "SessionTokens[redacted]";
        }
    }

    CustomerRefreshService(CustomerRefreshRepository sessions, CustomerAccountRepository accounts,
            CustomerAccessTokens accessTokens, @Value("${app.auth.refresh.lifetime}") String lifetime) {
        this.sessions = sessions;
        this.accounts = accounts;
        this.accessTokens = accessTokens;
        this.lifetime = Duration.parse(lifetime);
        if (this.lifetime.compareTo(Duration.ofSeconds(1)) < 0) {
            throw new IllegalArgumentException("APP_AUTH_REFRESH_LIFETIME must be at least one second");
        }
    }

    @Transactional
    Optional<SessionTokens> start(long accountId, long expectedVersion, String previousToken) {
        var account = accounts.lockEnabledVerifiedAccount(accountId)
                .filter(current -> current.authVersion() == expectedVersion);
        if (account.isEmpty()) {
            return Optional.empty();
        }
        logout(previousToken, null);
        var family = new CustomerRefreshRepository.Family(
                UUID.randomUUID(), accountId, Instant.now().plus(lifetime), false);
        sessions.insertFamily(family.id(), family.accountId(), family.expiresAt());
        BusinessEvents.committed("session_started", "account", accountId);
        return Optional.of(issue(family, account.get()));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    Optional<SessionTokens> rotate(String token, String expectedAccount) {
        if (!validToken(token)) {
            return Optional.empty();
        }
        byte[] hash = hash(token);
        var found = sessions.lockFamily(hash);
        if (found.isEmpty() || found.get().revoked()) {
            return Optional.empty();
        }
        var family = found.get();
        if (sessions.isRotated(hash)) {
            sessions.revoke(family.id());
            BusinessEvents.committed("refresh_replay_revoked", "account", family.accountId());
            // Returning normally commits the revocation before the controller returns 401.
            return Optional.empty();
        }
        requireExpectedAccount(family, expectedAccount);
        if (!family.expiresAt().isAfter(Instant.now())) {
            return Optional.empty();
        }
        var account = accounts.findEnabledVerifiedAccount(family.accountId());
        if (account.isEmpty()) {
            return Optional.empty();
        }
        sessions.markRotated(hash);
        return Optional.of(issue(family, account.get()));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    void logout(String token, String expectedAccount) {
        if (validToken(token)) {
            sessions.lockFamily(hash(token)).ifPresent(family -> {
                requireExpectedAccount(family, expectedAccount);
                if (!family.revoked()) {
                    sessions.revoke(family.id());
                    BusinessEvents.committed("session_ended", "account", family.accountId());
                }
            });
        }
    }

    private static void requireExpectedAccount(CustomerRefreshRepository.Family family, String expectedAccount) {
        if (expectedAccount != null && !Long.toString(family.accountId()).equals(expectedAccount)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The browser session has changed.");
        }
    }

    private SessionTokens issue(CustomerRefreshRepository.Family family, AuthenticatedAccount account) {
        byte[] entropy = new byte[32];
        random.nextBytes(entropy);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(entropy);
        sessions.insertToken(family.id(), hash(token));
        return new SessionTokens(accessTokens.issue(account), token, family.expiresAt(), account.id());
    }

    private static boolean validToken(String token) {
        return token != null && TOKEN_FORMAT.matcher(token).matches();
    }

    private static byte[] hash(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }
}
