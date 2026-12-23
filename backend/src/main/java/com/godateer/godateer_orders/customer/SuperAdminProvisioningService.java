package com.godateer.godateer_orders.customer;

import jakarta.validation.Validator;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SuperAdminProvisioningService {
    public enum Outcome { CREATED, INVALID_INPUT, ALREADY_EXISTS }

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
        if (name == null || !CustomerRegistrationService.validAccountField(name.strip(), 200)
                || normalizedEmail == null || !CustomerRegistrationService.validPassword(password)) {
            return Outcome.INVALID_INPUT;
        }
        return accounts.insertFirstSuperAdmin(name.strip(), email.strip(), normalizedEmail, passwords.encode(password))
                ? Outcome.CREATED : Outcome.ALREADY_EXISTS;
    }
}
