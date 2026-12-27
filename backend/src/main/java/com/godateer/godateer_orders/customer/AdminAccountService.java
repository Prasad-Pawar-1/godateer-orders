package com.godateer.godateer_orders.customer;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Locale;
import java.util.regex.Pattern;

import jakarta.validation.Validator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;

@Service
class AdminAccountService {
    private static final Logger LOG = LoggerFactory.getLogger(AdminAccountService.class);
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_-]{43}");
    private final SecureRandom random = new SecureRandom();
    private final AdminAccountRepository accounts;
    private final PasswordEncoder passwords;
    private final Validator validator;
    private final ObjectProvider<AdminInvitationSender> sender;
    private final TaskExecutor executor;
    private final AdminInvitationConfiguration invitation;

    AdminAccountService(AdminAccountRepository accounts, PasswordEncoder passwords, Validator validator,
            ObjectProvider<AdminInvitationSender> sender, @Qualifier("applicationTaskExecutor") TaskExecutor executor,
            AdminInvitationConfiguration invitation) {
        this.accounts = accounts;
        this.passwords = passwords;
        this.validator = validator;
        this.sender = sender;
        this.executor = executor;
        this.invitation = invitation;
    }

    AdminAccountRepository.Page list(String query, String status, String sort, String direction, int page, int size) {
        if (query.length() > 254 || query.indexOf(0) >= 0 || page < 0 || size < 1 || size > 100
                || !(direction.equals("asc") || direction.equals("desc"))) {
            throw invalid("Invalid administrator list options.");
        }
        try {
            if (!status.isEmpty()) {
                AdminAccountRepository.Status.valueOf(status);
            }
            return accounts.list(query.strip(), status, AdminAccountRepository.Sort.valueOf(sort.toUpperCase(Locale.ROOT)),
                    direction.equals("desc"), page, size);
        } catch (IllegalArgumentException error) {
            throw invalid("Invalid administrator list options.");
        }
    }

    @Transactional
    long invite(long actor, String name, String email) {
        String normalized = CustomerRegistrationService.normalizedEmail(email, validator);
        if (name == null || !CustomerRegistrationService.validAccountField(name.strip(), 200) || normalized == null) {
            throw invalid("Enter a valid name and email.");
        }
        long id = accounts.reserve(name.strip(), email.strip(), normalized, passwords.encode(newToken()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "An account already uses that email."));
        issue(actor, id, email.strip(), "invited");
        return id;
    }

    @Transactional
    void resend(long actor, long id) {
        var account = lockAdmin(id);
        if (account.verified()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This account has already accepted its invitation.");
        }
        issue(actor, id, account.email(), "resent");
    }

    @Transactional
    void setEnabled(long actor, long id, boolean enabled) {
        if (!lockAdmin(id).verified()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This account must accept its invitation first.");
        }
        if (accounts.setEnabled(id, enabled)) {
            afterCommit(() -> LOG.info("staff_management action={} actor_id={} admin_id={}",
                    enabled ? "enabled" : "disabled", actor, id));
        }
    }

    @Transactional
    void accept(String token, String password) {
        if (token == null || !TOKEN.matcher(token).matches() || !CustomerRegistrationService.validPassword(password)) {
            throw invalid("Enter a valid invitation and a password of 15–128 characters.");
        }
        byte[] hash = hash(token);
        long id = accounts.findValid(hash).orElseThrow(AdminAccountService::invalidInvitation);
        // All invitation mutations lock the account before changing the token or account.
        if (accounts.lock(id).filter(account -> !account.verified()).isEmpty() || !accounts.consume(id, hash)) {
            throw invalidInvitation();
        }
        accounts.activate(id, passwords.encode(password));
        afterCommit(() -> LOG.info("staff_management action=accepted admin_id={}", id));
    }

    private AdminAccountRepository.LockedAccount lockAdmin(long id) {
        return accounts.lock(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Administrator not found."));
    }

    private void issue(long actor, long id, String email, String action) {
        URI invitationPage = invitation.requirePage();
        String token = newToken();
        if (!accounts.issue(id, hash(token))) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Wait five minutes before resending.");
        }
        URI link = UriComponentsBuilder.fromUri(invitationPage).replaceQuery(null).fragment(token).build(true).toUri();
        afterCommit(() -> {
            LOG.info("staff_management action={} actor_id={} admin_id={}", action, actor, id);
            try {
                executor.execute(com.godateer.godateer_orders.observability.RequestContext.carry(() -> deliver(id, email, link)));
            } catch (RuntimeException failure) {
                LOG.warn("Administrator invitation could not be scheduled admin_id={}", id);
            }
        });
    }

    private void deliver(long id, String email, URI link) {
        try {
            var mail = sender.getIfAvailable();
            if (mail == null) {
                LOG.warn("Administrator invitation delivery is not configured admin_id={}", id);
                return;
            }
            mail.send(email, link);
        } catch (RuntimeException failure) {
            LOG.warn("Administrator invitation delivery failed admin_id={}", id);
        }
    }

    private String newToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static byte[] hash(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private static void afterCommit(Runnable operation) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                operation.run();
            }
        });
    }

    private static ResponseStatusException invalidInvitation() {
        return invalid("This invitation is invalid, expired or already used.");
    }

    private static ResponseStatusException invalid(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
