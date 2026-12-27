package com.godateer.godateer_orders.customer;

import jakarta.validation.Validator;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SuperAdminProvisioningService {
    public enum Outcome { CREATED, INVALID_NAME, INVALID_EMAIL, INVALID_PASSWORD, ALREADY_EXISTS }

    private final CustomerAccountRepository accounts;
    private final PasswordEncoder passwords;
    private final Validator validator;

    SuperAdminProvisioningService(CustomerAccountRepository accounts, PasswordEncoder passwords, Validator validator) {
        this.accounts = accounts;
        this.passwords = passwords;
        this.validator = validator;
    }

    @Transactional
    public Outcome provision(String name, String email, String password) {
        String normalizedEmail = CustomerRegistrationService.normalizedEmail(email, validator);
        if (name == null || !CustomerRegistrationService.validAccountField(name.strip(), 200)) {
            return Outcome.INVALID_NAME;
        }
        if (normalizedEmail == null) {
            return Outcome.INVALID_EMAIL;
        }
        if (!CustomerRegistrationService.validPassword(password)) {
            return Outcome.INVALID_PASSWORD;
        }
        return accounts.insertFirstSuperAdmin(name.strip(), email.strip(), normalizedEmail, passwords.encode(password))
                ? Outcome.CREATED : Outcome.ALREADY_EXISTS;
    }
}
