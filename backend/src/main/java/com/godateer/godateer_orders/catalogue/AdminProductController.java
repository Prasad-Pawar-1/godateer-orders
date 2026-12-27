package com.godateer.godateer_orders.catalogue;

import java.math.BigDecimal;
import java.security.Principal;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/products")
class AdminProductController {
    private final AdminProductService products;

    AdminProductController(AdminProductService products) {
        this.products = products;
    }

    @GetMapping
    ResponseEntity<AdminProductRepository.Page<AdminProductRepository.Product>> list(@RequestParam(defaultValue = "") String query,
            @RequestParam(defaultValue = "") String status, @RequestParam(defaultValue = "name") String sort,
            @RequestParam(defaultValue = "asc") String direction, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return response(HttpStatus.OK, products.list(query, status, sort, direction, page, size));
    }

    @PostMapping
    ResponseEntity<AdminProductRepository.Product> create(@RequestBody Create body) {
        return response(HttpStatus.CREATED, products.create(body));
    }

    @PutMapping("/{id}")
    ResponseEntity<AdminProductRepository.Product> update(@PathVariable long id, @RequestBody Edit body) {
        return response(HttpStatus.OK, products.update(id, body));
    }

    @PostMapping("/{id}/adjustments")
    ResponseEntity<AdminProductRepository.Movement> adjust(@PathVariable long id, Principal actor,
            @RequestBody Adjustment body) {
        return response(HttpStatus.CREATED, products.adjust(id, Long.parseLong(actor.getName()), body));
    }

    @GetMapping("/{id}/movements")
    ResponseEntity<AdminProductRepository.Page<AdminProductRepository.Movement>> movements(@PathVariable long id,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return response(HttpStatus.OK, products.history(id, page, size));
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ProblemDetail> problem(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode()).cacheControl(CacheControl.noStore()).body(error.getBody());
    }

    private <T> ResponseEntity<T> response(HttpStatus status, T body) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(body);
    }

    record Create(String sku, String name, String description, BigDecimal packWeightGrams, BigDecimal price) {}
    record Edit(String name, String description, BigDecimal packWeightGrams, BigDecimal price, Boolean active) {}
    record Adjustment(AdminProductService.MovementType type, BigDecimal quantity, String reason, BigDecimal expectedQuantity) {}
}
