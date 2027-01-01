package com.godateer.godateer_orders.customer;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

@RestController
class OrderController {
    private final OrderService orders;

    OrderController(OrderService orders) { this.orders = orders; }

    @PostMapping("/api/customer/orders")
    ResponseEntity<OrderService.Detail> place(@AuthenticationPrincipal AuthenticatedAccount actor,
            @RequestHeader("Idempotency-Key") UUID key, @RequestBody Placement body) {
        return response(orders.place(actor, key, body.addressId(), body.revision()));
    }

    @GetMapping("/api/customer/orders")
    ResponseEntity<OrderService.Page> customer(@AuthenticationPrincipal AuthenticatedAccount actor,
            @RequestParam(defaultValue = "0") int page) {
        return response(orders.list(actor.id(), false, "", "", null, null, page, "desc"));
    }

    @GetMapping("/api/customer/orders/{id}")
    ResponseEntity<OrderService.Detail> customerDetail(@AuthenticationPrincipal AuthenticatedAccount actor, @PathVariable long id) {
        return response(orders.detail(id, actor.id(), false));
    }

    @PatchMapping("/api/customer/orders/{id}/cancel")
    ResponseEntity<OrderService.Detail> cancel(@AuthenticationPrincipal AuthenticatedAccount actor, @PathVariable long id,
            @RequestBody Cancellation body) {
        return response(orders.transition(id, actor, false, new Transition("PLACED", "CANCELLED", body.reason(), false, null)));
    }

    @GetMapping("/api/admin/orders")
    ResponseEntity<OrderService.Page> staff(@AuthenticationPrincipal AuthenticatedAccount actor,
            @RequestParam(defaultValue = "") String query, @RequestParam(defaultValue = "") String status,
            @RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "desc") String direction) {
        return response(orders.list(actor.id(), true, query, status, from, to, page, direction));
    }

    @GetMapping("/api/admin/orders/{id}")
    ResponseEntity<OrderService.Detail> staffDetail(@AuthenticationPrincipal AuthenticatedAccount actor, @PathVariable long id) {
        return response(orders.detail(id, actor.id(), true));
    }

    @PatchMapping("/api/admin/orders/{id}/status")
    ResponseEntity<OrderService.Detail> status(@AuthenticationPrincipal AuthenticatedAccount actor, @PathVariable long id,
            @RequestBody Transition body) {
        return response(orders.transition(id, actor, true, body));
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ProblemDetail> problem(ResponseStatusException failure) {
        return ResponseEntity.status(failure.getStatusCode()).cacheControl(CacheControl.noStore()).body(failure.getBody());
    }

    private <T> ResponseEntity<T> response(T body) { return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body); }

    record Placement(long addressId, String revision) {}
    record Cancellation(String reason) {}
    record Transition(String expectedStatus, String status, String reason, Boolean cashCollected,
            List<ReturnInput> returns) {}
    record ReturnInput(String sku, JsonNode sellable, JsonNode unsellable) {}
    record ReturnItem(String sku, Integer sellable, Integer unsellable) {}
}
