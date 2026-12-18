package com.godateer.godateer_orders.customer;

import java.util.OptionalLong;

import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.password.PasswordEncoder;

import static com.godateer.godateer_orders.customer.CustomerRegistrationService.Outcome.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CustomerRegistrationServiceTests {
    private static final ValidatorFactory VALIDATION = Validation.buildDefaultValidatorFactory();
    private final CustomerAccountRepository accounts = mock(CustomerAccountRepository.class);
    private final EmailVerificationService verification = mock(EmailVerificationService.class);
    private final PasswordEncoder encoder = new CustomerPasswordConfiguration().customerPasswordEncoder();
    private final CustomerRegistrationService registration =
            new CustomerRegistrationService(accounts, encoder, VALIDATION.getValidator(), verification);

    @AfterAll
    static void closeValidatorFactory() {
        VALIDATION.close();
    }

    @Test
    void registersWithNormalizedEmailAndHashesTheEntirePassword() {
        String password = " " + "🔒".repeat(126) + " ";
        when(accounts.insertUnverifiedCustomer(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(OptionalLong.of(42));

        assertEquals(REGISTERED, registration.register("  Customer  ", "\tI.Test+Shop@Example.COM\n", password));

        var hash = ArgumentCaptor.forClass(String.class);
        verify(accounts).insertUnverifiedCustomer(
                eq("Customer"), eq("I.Test+Shop@Example.COM"), eq("i.test+shop@example.com"), hash.capture());
        verify(verification).issue(42, "I.Test+Shop@Example.COM");
        assertTrue(hash.getValue().startsWith("$argon2id$"));
        assertTrue(encoder.matches(password, hash.getValue()));
        assertFalse(encoder.matches(password.strip(), hash.getValue()));
        assertFalse(encoder.matches(" " + "🔒".repeat(125) + "X ", hash.getValue()));
    }

    @ParameterizedTest
    @CsvSource(value = {
            "'   ', customer@example.com, 15",
            "Customer, '  ', 15",
            "Customer, invalid-email, 15",
            "Customer, customer@example.com, 14",
            "Customer, customer@example.com, 129",
            "NULL, customer@example.com, 15",
            "Customer, NULL, 15"
    }, nullValues = "NULL")
    void rejectsInvalidInputBeforeHashingOrStorage(String name, String email, int passwordLength) {
        PasswordEncoder unusedEncoder = mock(PasswordEncoder.class);
        var service = new CustomerRegistrationService(accounts, unusedEncoder, VALIDATION.getValidator(), verification);
        assertEquals(INVALID_INPUT, service.register(name, email, "x".repeat(passwordLength)));
        verifyNoInteractions(accounts, unusedEncoder, verification);
    }

    @Test
    void reportsTheRepositoryConflictAsDuplicateEmail() {
        when(accounts.insertUnverifiedCustomer(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(OptionalLong.empty());
        assertEquals(DUPLICATE_EMAIL, registration.register("Customer", " CUSTOMER@example.com ", " ".repeat(15)));
        verify(accounts).insertUnverifiedCustomer(
                eq("Customer"), eq("CUSTOMER@example.com"), eq("customer@example.com"), anyString());
        verifyNoInteractions(verification);
    }
}
