package com.godateer.godateer_orders.customer;

import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

@RestController
class CustomerManagementController {
    private final CustomerManagementService accounts;
    private final CustomerAddresses addresses;

    CustomerManagementController(CustomerManagementService accounts, CustomerAddresses addresses) {
        this.accounts = accounts;
        this.addresses = addresses;
    }

    @GetMapping("/api/admin/customers")
    ResponseEntity<CustomerManagementRepository.Page> list(@RequestParam(defaultValue = "") String query,
            @RequestParam(defaultValue = "") String verification, @RequestParam(defaultValue = "") String status,
            @RequestParam(defaultValue = "registered") String sort, @RequestParam(defaultValue = "desc") String direction,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return ok(accounts.list(query, verification, status, sort, direction, page, size));
    }

    @GetMapping("/api/admin/customers/{id}")
    ResponseEntity<CustomerManagementRepository.Summary> detail(@PathVariable long id) { return ok(accounts.detail(id)); }

    @PatchMapping("/api/admin/customers/{id}/status")
    ResponseEntity<Void> status(@PathVariable long id, @AuthenticationPrincipal AuthenticatedAccount actor, @RequestBody Status body) {
        if (body.enabled() == null || !body.enabled().isBoolean()) throw CustomerManagementService.bad("Provide a boolean enabled value.");
        accounts.setEnabled(id, body.enabled().booleanValue(), actor);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/customer/profile")
    ResponseEntity<CustomerManagementRepository.Profile> profile(@AuthenticationPrincipal AuthenticatedAccount actor) {
        return ok(accounts.profile(actor));
    }

    @PutMapping("/api/customer/profile")
    ResponseEntity<CustomerManagementRepository.Profile> update(@AuthenticationPrincipal AuthenticatedAccount actor, @RequestBody Profile body) {
        return ok(accounts.update(actor, body.name(), body.contactNumber()));
    }

    @PostMapping("/api/customer/password")
    ResponseEntity<Void> password(@AuthenticationPrincipal AuthenticatedAccount actor, @RequestBody Password body) {
        accounts.changePassword(actor, body.currentPassword(), body.newPassword());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/customer/addresses")
    ResponseEntity<List<CustomerAddresses.Address>> addresses(@AuthenticationPrincipal AuthenticatedAccount actor) {
        return ok(addresses.list(actor.id()));
    }

    @PostMapping("/api/customer/addresses")
    ResponseEntity<CustomerAddresses.Address> create(@AuthenticationPrincipal AuthenticatedAccount actor,
            @RequestBody CustomerAddresses.Input body) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(addresses.create(actor, body));
    }

    @PutMapping("/api/customer/addresses/{id}")
    ResponseEntity<CustomerAddresses.Address> edit(@AuthenticationPrincipal AuthenticatedAccount actor, @PathVariable long id,
            @RequestBody CustomerAddresses.Input body) { return ok(addresses.update(actor, id, body)); }

    @DeleteMapping("/api/customer/addresses/{id}")
    ResponseEntity<Void> delete(@AuthenticationPrincipal AuthenticatedAccount actor, @PathVariable long id) {
        addresses.remove(actor, id);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/api/customer/addresses/{id}/default")
    ResponseEntity<Void> makeDefault(@AuthenticationPrincipal AuthenticatedAccount actor, @PathVariable long id) {
        addresses.makeDefault(actor, id);
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ProblemDetail> problem(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode()).cacheControl(CacheControl.noStore()).body(error.getBody());
    }

    private <T> ResponseEntity<T> ok(T body) { return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body); }

    record Status(JsonNode enabled) {}
    record Profile(String name, String contactNumber) {}
    record Password(String currentPassword, String newPassword) {
        @Override public String toString() { return "Password[redacted]"; }
    }
}
