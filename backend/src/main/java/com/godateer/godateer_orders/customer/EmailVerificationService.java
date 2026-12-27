package com.godateer.godateer_orders.customer;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.regex.Pattern;
import com.godateer.godateer_orders.observability.BusinessEvents;
import com.godateer.godateer_orders.observability.RequestContext;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.task.TaskExecutor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.util.UriComponentsBuilder;

@Service
class EmailVerificationService {
    private static final Logger LOGGER = LoggerFactory.getLogger(EmailVerificationService.class);
    private static final Pattern TOKEN_FORMAT = Pattern.compile("[A-Za-z0-9_-]{43}");
    private final SecureRandom random = new SecureRandom();
    private final EmailVerificationRepository tokens;
    private final PasswordEncoder passwords;
    private final ObjectProvider<VerificationEmailSender> sender;
    private final TaskExecutor deliveryExecutor;
    private final URI confirmationPage;

    EmailVerificationService(EmailVerificationRepository tokens, PasswordEncoder passwords,
            ObjectProvider<VerificationEmailSender> sender,
            @Qualifier("applicationTaskExecutor") TaskExecutor deliveryExecutor,
            @Value("${app.auth.confirmation-page}") URI confirmationPage) {
        this.tokens = tokens;
        this.passwords = passwords;
        this.sender = sender;
        this.deliveryExecutor = deliveryExecutor;
        this.confirmationPage = confirmationPage;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    void issue(long accountId, String email) {
        byte[] entropy = new byte[32];
        random.nextBytes(entropy);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(entropy);
        tokens.insert(accountId, hash(token));
        URI link = UriComponentsBuilder.fromUri(confirmationPage).fragment(token).build(true).toUri();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    deliveryExecutor.execute(RequestContext.carry(() -> deliver(accountId, email, link)));
                } catch (RuntimeException failure) {
                    LOGGER.warn("Verification email delivery could not be scheduled after the transaction committed");
                }
            }
        });
    }

    @Transactional
    public void resend(String normalizedEmail) {
        var recipient = tokens.lockUnverifiedRecipient(normalizedEmail);
        if (recipient.isEmpty() || tokens.hasRecentLink(recipient.get().accountId())) {
            return;
        }
        var account = recipient.get();
        tokens.deleteExpiredLinks(account.accountId());
        issue(account.accountId(), account.email());
    }

    @Transactional
    boolean verify(String token, String password) {
        if (token == null || !TOKEN_FORMAT.matcher(token).matches()
                || !CustomerRegistrationService.validPassword(password)) {
            return false;
        }
        byte[] tokenHash = hash(token);
        return tokens.findCandidate(tokenHash)
                .filter(candidate -> passwords.matches(password, candidate.passwordHash()))
                .map(candidate -> {
                    boolean activated = tokens.consumeAndVerify(candidate.accountId(), tokenHash);
                    if (activated) BusinessEvents.committed("customer_activated", "account", candidate.accountId());
                    return activated;
                })
                .orElse(false);
    }

    private void deliver(long id, String email, URI link) {
        try {
            VerificationEmailSender mail = sender.getIfAvailable();
            if (mail == null) {
                LOGGER.warn("verification_delivery_unconfigured account_id={}", id);
                return;
            }
            mail.send(email, link);
        } catch (RuntimeException failure) {
            // Sender exceptions can contain the recipient or confirmation link.
            LOGGER.warn("verification_delivery_failed account_id={}", id);
        }
    }

    private static byte[] hash(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }
}
