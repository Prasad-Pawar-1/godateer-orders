package com.godateer.godateer_orders.customer;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import com.godateer.godateer_orders.observability.BusinessEvents;

import jakarta.validation.Validator;
import jakarta.validation.constraints.Email;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CustomerRegistrationService {
    public enum Outcome {
        REGISTERED,
        INVALID_INPUT,
        DUPLICATE_EMAIL
    }

    private record EmailAddress(@Email String value) {}

    private final CustomerAccountRepository accounts;
    private final PasswordEncoder passwordEncoder;
    private final Validator validator;
    private final EmailVerificationService verification;

    CustomerRegistrationService(CustomerAccountRepository accounts, PasswordEncoder passwordEncoder,
            Validator validator, EmailVerificationService verification) {
        this.accounts = accounts;
        this.passwordEncoder = passwordEncoder;
        this.validator = validator;
        this.verification = verification;
    }

    @Transactional
    public Outcome register(String name, String email, String password) {
        if (name == null || email == null || !validPassword(password)) {
            return Outcome.INVALID_INPUT;
        }

        String trimmedName = name.strip();
        String trimmedEmail = email.strip();
        String normalizedEmail = normalizedEmail(trimmedEmail, validator);
        if (!validAccountField(trimmedName, 200) || normalizedEmail == null) {
            return Outcome.INVALID_INPUT;
        }

        String passwordHash = passwordEncoder.encode(password);
        var accountId = accounts.insertUnverifiedCustomer(trimmedName, trimmedEmail, normalizedEmail, passwordHash);
        if (accountId.isEmpty()) {
            return Outcome.DUPLICATE_EMAIL;
        }
        verification.issue(accountId.getAsLong(), trimmedEmail);
        BusinessEvents.committed("customer_registered", "account", accountId.getAsLong());
        return Outcome.REGISTERED;
    }

    static boolean validPassword(String password) {
        return validPassword(password, 15);
    }

    static boolean validPassword(String password, int minimumLength) {
        if (password == null || password.length() > 256) {
            return false;
        }
        int length = password.codePointCount(0, password.length());
        return length >= minimumLength && length <= 128 && StandardCharsets.UTF_8.newEncoder().canEncode(password);
    }

    static String normalizedEmail(String email, Validator validator) {
        if (email == null) {
            return null;
        }
        String trimmed = email.strip();
        String normalized = trimmed.toLowerCase(Locale.ROOT);
        if (!validAccountField(trimmed, 254) || !validAccountField(normalized, 254)
                || !validator.validate(new EmailAddress(trimmed)).isEmpty()) {
            return null;
        }
        return normalized;
    }

    static boolean validAccountField(String value, int maxLength) {
        return !value.isEmpty() && value.codePointCount(0, value.length()) <= maxLength
                && value.indexOf(0) == -1 && StandardCharsets.UTF_8.newEncoder().canEncode(value);
    }
}
