package com.godateer.godateer_orders.customer;

import java.util.UUID;

import jakarta.validation.Validator;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
class CustomerLoginService {
    enum Outcome { AUTHENTICATED, INVALID_INPUT, INVALID_CREDENTIALS }

    record LoginResult(Outcome outcome, CustomerRefreshService.SessionTokens tokens) {}

    private final CustomerAccountRepository accounts;
    private final PasswordEncoder passwords;
    private final Validator validator;
    private final CustomerRefreshService sessions;
    private final String dummyHash;

    CustomerLoginService(CustomerAccountRepository accounts, PasswordEncoder passwords, Validator validator,
            CustomerRefreshService sessions) {
        this.accounts = accounts;
        this.passwords = passwords;
        this.validator = validator;
        this.sessions = sessions;
        this.dummyHash = passwords.encode(UUID.randomUUID().toString());
    }

    LoginResult login(String email, String password, String previousToken) {
        String normalizedEmail = CustomerRegistrationService.normalizedEmail(email, validator);
        if (normalizedEmail == null || !CustomerRegistrationService.validPassword(password, 1)) {
            return new LoginResult(Outcome.INVALID_INPUT, null);
        }

        var account = accounts.findCredentials(normalizedEmail);
        boolean matches = passwords.matches(password,
                account.map(CustomerAccountRepository.Credentials::passwordHash).orElse(dummyHash));
        if (!matches || account.isEmpty() || !account.get().verified() || !account.get().enabled()) {
            return new LoginResult(Outcome.INVALID_CREDENTIALS, null);
        }

        return sessions.start(account.get().id(), account.get().authVersion(), previousToken)
                .map(tokens -> new LoginResult(Outcome.AUTHENTICATED, tokens))
                .orElseGet(() -> new LoginResult(Outcome.INVALID_CREDENTIALS, null));
    }
}
