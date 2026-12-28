package com.godateer.godateer_orders.customer;

import java.math.BigDecimal;
import org.springframework.http.CacheControl;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/customer")
class CartController {
    private final CustomerCartService carts;
    CartController(CustomerCartService carts) { this.carts = carts; }

    @GetMapping("/cart")
    ResponseEntity<CustomerCartService.Cart> cart(@AuthenticationPrincipal AuthenticatedAccount actor) {
        return ok(carts.cart(actor.id()));
    }

    @PostMapping("/cart/items/{id}")
    ResponseEntity<CustomerCartService.Cart> add(@AuthenticationPrincipal AuthenticatedAccount actor,
            @PathVariable long id, @RequestBody Quantity body) {
        return ok(carts.change(actor, id, body.quantity(), true, null));
    }

    @PutMapping("/cart/items/{id}")
    ResponseEntity<CustomerCartService.Cart> update(@AuthenticationPrincipal AuthenticatedAccount actor,
            @PathVariable long id, @RequestBody Quantity body) {
        return ok(carts.change(actor, id, body.quantity(), false, body.expectedPricePaise()));
    }

    @DeleteMapping("/cart/items/{id}")
    ResponseEntity<CustomerCartService.Cart> remove(@AuthenticationPrincipal AuthenticatedAccount actor, @PathVariable long id) {
        return ok(carts.remove(actor, id));
    }

    @DeleteMapping("/cart")
    ResponseEntity<CustomerCartService.Cart> clear(@AuthenticationPrincipal AuthenticatedAccount actor) {
        return ok(carts.remove(actor, null));
    }

    @GetMapping("/checkout")
    ResponseEntity<CustomerCartService.Checkout> checkout(@AuthenticationPrincipal AuthenticatedAccount actor,
            @RequestParam(required = false) Long addressId) {
        return ok(carts.checkout(actor.id(), addressId));
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ProblemDetail> problem(ResponseStatusException failure) {
        return ResponseEntity.status(failure.getStatusCode()).cacheControl(CacheControl.noStore()).body(failure.getBody());
    }

    private <T> ResponseEntity<T> ok(T value) { return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value); }
    record Quantity(BigDecimal quantity, Integer expectedPricePaise) {}
}
