package com.godateer.godateer_orders.customer;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class AdminAccountController {
    private final AdminAccountService service;

    AdminAccountController(AdminAccountService service) {
        this.service = service;
    }

    @GetMapping("/api/admin/accounts")
    ResponseEntity<AdminAccountRepository.Page> list(@RequestParam(defaultValue = "") String query,
            @RequestParam(defaultValue = "") String status, @RequestParam(defaultValue = "name") String sort,
            @RequestParam(defaultValue = "asc") String direction, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(service.list(query, status, sort, direction, page, size));
    }

    @PostMapping("/api/admin/accounts")
    ResponseEntity<Invited> invite(@AuthenticationPrincipal AuthenticatedAccount actor, @RequestBody Invite body) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(new Invited(service.invite(actor.id(), body.name(), body.email())));
    }

    @PostMapping("/api/admin/accounts/{id}/resend")
    ResponseEntity<Void> resend(@AuthenticationPrincipal AuthenticatedAccount actor, @PathVariable long id) {
        service.resend(actor.id(), id);
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/api/admin/accounts/{id}/status")
    ResponseEntity<Void> status(@AuthenticationPrincipal AuthenticatedAccount actor, @PathVariable long id,
            @RequestBody StatusChange body) {
        if (body.enabled() == null || !body.enabled().isBoolean()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Provide a boolean enabled value.");
        }
        service.setEnabled(actor.id(), id, body.enabled().booleanValue());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/auth/accept-admin-invitation")
    ResponseEntity<Void> accept(@RequestBody Acceptance body) {
        service.accept(body.token(), body.password());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<org.springframework.http.ProblemDetail> problem(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode()).cacheControl(CacheControl.noStore()).body(error.getBody());
    }

    private record Invited(long id) {}
    private record Invite(String name, String email) {
        @Override
        public String toString() { return "Invite[redacted]"; }
    }
    private record StatusChange(tools.jackson.databind.JsonNode enabled) {}
    private record Acceptance(String token, String password) {
        @Override
        public String toString() { return "Acceptance[redacted]"; }
    }
}
