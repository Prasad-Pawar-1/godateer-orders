package com.godateer.godateer_orders.customer;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.util.UriComponentsBuilder;

@Service
class PasswordResetService {
    private static final Logger LOG = LoggerFactory.getLogger(PasswordResetService.class);
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_-]{43}");
    private final SecureRandom random = new SecureRandom();
    private final JdbcClient jdbc;
    private final CustomerManagementRepository accounts;
    private final PasswordEncoder passwords;
    private final ObjectProvider<PasswordResetSender> sender;
    private final URI page;

    PasswordResetService(JdbcClient jdbc, CustomerManagementRepository accounts, PasswordEncoder passwords,
            ObjectProvider<PasswordResetSender> sender, Environment environment,
            @Value("${app.auth.reset-page}") String configuredPage) {
        this.jdbc = jdbc;
        this.accounts = accounts;
        this.passwords = passwords;
        this.sender = sender;
        this.page = configuredPage.isBlank() ? null : URI.create(configuredPage);
        boolean production = environment.acceptsProfiles(Profiles.of("prod"));
        if (page != null && (page.getHost() == null || page.getUserInfo() != null || page.getFragment() != null
                || !("https".equalsIgnoreCase(page.getScheme()) || (!production && "http".equalsIgnoreCase(page.getScheme()))))) {
            throw new IllegalStateException("Configure an absolute HTTPS password-reset page (HTTP is allowed locally).");
        }
    }

    @Transactional
    public void issue(String normalizedEmail) {
        if (page == null) {
            LOG.warn("password_reset_skipped reason=reset_page_unconfigured");
            return;
        }
        if (sender.getIfAvailable() == null) {
            LOG.warn("password_reset_skipped reason=sender_unconfigured");
            return;
        }
        var candidate = accounts.lockRecipient(normalizedEmail);
        if (candidate.isEmpty()) {
            LOG.info("password_reset_skipped reason=no_eligible_account");
            return;
        }
        var account = candidate.get();
        byte[] entropy = new byte[32];
        random.nextBytes(entropy);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(entropy);
        int written = jdbc.sql("""
                INSERT INTO public.customer_password_resets (customer_id, token_hash, issued_at, expires_at)
                VALUES (:id, :hash, clock_timestamp(), clock_timestamp() + interval '30 minutes')
                ON CONFLICT (customer_id) DO UPDATE SET token_hash = EXCLUDED.token_hash,
                    issued_at = EXCLUDED.issued_at, expires_at = EXCLUDED.expires_at
                WHERE customer_password_resets.issued_at <= clock_timestamp() - interval '5 minutes'
                """).param("id", account.id()).param("hash", hash(token)).update();
        if (written == 0) {
            LOG.info("password_reset_skipped reason=cooldown account_id={}", account.id());
            return;
        }
        URI link = UriComponentsBuilder.fromUri(page).fragment(token).build(true).toUri();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() {
                LOG.info("password_reset_token_committed account_id={}", account.id());
                try {
                    sender.getObject().send(account.email(), link);
                    LOG.info("password_reset_delivered account_id={}", account.id());
                } catch (RuntimeException failure) {
                    LOG.warn("password_reset_delivery_failed account_id={} exception_type={}",
                            account.id(), failure.getClass().getSimpleName());
                }
            }
        });
    }

    @Transactional
    public boolean reset(String token, String newPassword) {
        if (token == null || !TOKEN.matcher(token).matches() || !CustomerRegistrationService.validPassword(newPassword)) return false;
        byte[] hash = hash(token);
        var id = jdbc.sql("""
                SELECT customer_id FROM public.customer_password_resets WHERE token_hash = :hash AND expires_at > clock_timestamp()
                """).param("hash", hash).query(Long.class).optional();
        if (id.isEmpty() || accounts.lockEligible(id.get()).isEmpty()) return false;
        int deleted = jdbc.sql("""
                DELETE FROM public.customer_password_resets
                WHERE customer_id = :id AND token_hash = :hash AND expires_at > clock_timestamp()
                """).param("id", id.get()).param("hash", hash).update();
        if (deleted != 1) return false;
        accounts.changePassword(id.get(), passwords.encode(newPassword));
        return true;
    }

    private byte[] hash(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable");
        }
    }
}
