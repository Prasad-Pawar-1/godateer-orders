package com.godateer.godateer_orders.customer;

import java.util.Map;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class CustomerManagementService {
    private static final Map<String, String> ORDER = Map.of("name", "lower(name)", "email", "normalized_email",
            "registered", "registered_at", "status", "enabled");
    private final CustomerManagementRepository accounts;
    private final PasswordEncoder passwords;
    private final PasswordChangeNotification notification;

    CustomerManagementService(CustomerManagementRepository accounts, PasswordEncoder passwords,
            PasswordChangeNotification notification) {
        this.accounts = accounts;
        this.passwords = passwords;
        this.notification = notification;
    }

    CustomerManagementRepository.Page list(String query, String verification, String status,
            String sort, String direction, int page, int size) {
        if (query.length() > 254 || page < 0 || size < 1 || size > 100 || !ORDER.containsKey(sort)
                || !Set.of("asc", "desc").contains(direction) || !Set.of("", "ENABLED", "DISABLED").contains(status)
                || !Set.of("", "VERIFIED", "UNVERIFIED").contains(verification)) {
            throw bad("Invalid customer filters or pagination.");
        }
        return accounts.list(query.strip(), verification, status, ORDER.get(sort) + ("desc".equals(direction) ? " DESC" : " ASC"), page, size);
    }

    CustomerManagementRepository.Summary detail(long id) { return accounts.detail(id).orElseThrow(CustomerManagementService::notFound); }

    CustomerManagementRepository.Profile profile(AuthenticatedAccount actor) {
        return accounts.profile(actor.id()).orElseThrow(CustomerManagementService::unauthorized);
    }

    @Transactional
    public void setEnabled(long id, Boolean enabled, AuthenticatedAccount actor) {
        if (enabled == null) throw bad("Provide the enabled status.");
        accounts.setEnabled(id, enabled, actor.id());
    }

    @Transactional
    public CustomerManagementRepository.Profile update(AuthenticatedAccount actor, String name, String phone) {
        String cleanedName = required(name, 200, "Name");
        String cleanedPhone = phone == null || phone.isBlank() ? null : contact(phone);
        accounts.lockCurrent(actor).orElseThrow(CustomerManagementService::unauthorized);
        accounts.updateProfile(actor.id(), cleanedName, cleanedPhone);
        return profile(actor);
    }

    @Transactional
    public void changePassword(AuthenticatedAccount actor, String current, String replacement) {
        if (!CustomerRegistrationService.validPassword(current, 1)) throw bad("Enter the current password.");
        if (!CustomerRegistrationService.validPassword(replacement)) throw bad("Use 15–128 characters for the new password.");
        var account = accounts.lockCurrent(actor).orElseThrow(CustomerManagementService::unauthorized);
        if (!passwords.matches(current, account.passwordHash())) throw bad("The current password is incorrect.");
        accounts.changePassword(actor.id(), passwords.encode(replacement));
        notification.afterCommit(account.id(), account.email());
    }

    static String required(String value, int max, String label) {
        if (value == null || !CustomerRegistrationService.validAccountField(value.strip(), max)) {
            throw bad(label + " is required and must be at most " + max + " characters.");
        }
        return value.strip();
    }

    static String optional(String value, int max, String label) {
        return value == null || value.isBlank() ? null : required(value, max, label);
    }

    static String contact(String phone) {
        if (phone == null || !phone.strip().matches("[6-9][0-9]{9}")) throw bad("Enter a valid 10-digit Indian mobile number.");
        return phone.strip();
    }

    static ResponseStatusException notFound() { return new ResponseStatusException(HttpStatus.NOT_FOUND, "Record not found."); }
    static ResponseStatusException unauthorized() { return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Sign in again."); }
    static ResponseStatusException bad(String message) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, message); }
    static ResponseStatusException conflict(String message) { return new ResponseStatusException(HttpStatus.CONFLICT, message); }
}
