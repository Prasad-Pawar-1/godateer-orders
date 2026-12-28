package com.godateer.godateer_orders.catalogue;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import com.godateer.godateer_orders.observability.BusinessEvents;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class AdminProductService {
    private static final Map<String, String> SORT = Map.of("name", "lower(name)", "sku", "sku",
            "price", "price_paise", "stock", "stock_quantity", "updated", "updated_at");
    private final AdminProductRepository products;

    AdminProductService(AdminProductRepository products) {
        this.products = products;
    }

    AdminProductRepository.Page<AdminProductRepository.Product> list(String query, String status, String sort,
            String direction, int page, int size) {
        pagination(page, size);
        if (query.length() > 200 || !Set.of("", "ACTIVE", "INACTIVE").contains(status)
                || !SORT.containsKey(sort) || !Set.of("asc", "desc").contains(direction)) {
            throw bad("Invalid search, status or sort.");
        }
        return products.list(query.strip(), status, SORT.get(sort) + ("desc".equals(direction) ? " DESC" : " ASC"),
                page, size);
    }

    @Transactional
    public AdminProductRepository.Product create(AdminProductController.Create body) {
        String sku = required(body.sku(), 80, "SKU").toUpperCase(Locale.ROOT);
        if (!sku.matches("[A-Z0-9]+(?:-[A-Z0-9]+)*")) throw bad("Use letters, digits and hyphens for the SKU.");
        int grams = wholeNumber(body.packWeightGrams(), 1, "Pack weight");
        var values = values(body.name(), body.description(), body.price(), false);
        try {
            var product = products.create(sku, sku.toLowerCase(Locale.ROOT), grams, values);
            BusinessEvents.committed("product_created", "product", product.id());
            return product;
        } catch (DuplicateKeyException duplicate) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The SKU or its catalogue slug already exists.");
        }
    }

    @Transactional
    public AdminProductRepository.Product update(long id, AdminProductController.Edit body) {
        if (body.active() == null) throw bad("Provide the active status.");
        Integer expectedWeight = body.packWeightGrams() == null ? null : wholeNumber(body.packWeightGrams(), 1, "Pack weight");
        var values = values(body.name(), body.description(), body.price(), body.active());
        var previous = products.lockEditState(id).orElseThrow(this::missing);
        if (expectedWeight != null && expectedWeight != previous.packWeightGrams()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Pack weight cannot change. Create a new SKU for a different pack size.");
        }
        var updated = products.update(id, values).orElseThrow(this::missing);
        if (previous.pricePaise() != updated.pricePaise()) BusinessEvents.committed("product_price_changed", "product", id);
        if (previous.active() != updated.active()) BusinessEvents.committed("product_availability_changed", "product", id);
        return updated;
    }

    private AdminProductRepository.ProductValues values(String name, String description, BigDecimal price, boolean active) {
        if (price == null || price.signum() <= 0 || price.stripTrailingZeros().scale() > 2
                || price.compareTo(BigDecimal.valueOf(Integer.MAX_VALUE, 2)) > 0) {
            throw bad("Price must be positive, fit in integer paise and have at most two decimal places.");
        }
        return new AdminProductRepository.ProductValues(required(name, 200, "Name"),
                required(description, 2000, "Description"), price.movePointRight(2).setScale(0, RoundingMode.UNNECESSARY), active);
    }

    @Transactional
    public AdminProductRepository.Movement adjust(long id, long actor, AdminProductController.Adjustment body) {
        String reason = required(body.reason(), 500, "Reason");
        if (body.type() == null) throw bad("Provide a valid movement type.");
        int quantity = wholeNumber(body.quantity(), body.type() == MovementType.ADJUST ? 0 : 1, "Packet quantity");
        int previous = products.lockStock(id).orElseThrow(this::missing);
        if (body.type() == MovementType.ADJUST) {
            int expected = wholeNumber(body.expectedQuantity(), 0, "Previously observed balance");
            if (expected != previous) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Stock changed. Review the current balance.");
            }
        }
        long next = switch (body.type()) {
            case ADD -> (long) previous + quantity;
            case REDUCE -> (long) previous - quantity;
            case ADJUST -> quantity;
        };
        if (next < 0 || next > Integer.MAX_VALUE || next == previous) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Stock must change and remain within the supported range.");
        }
        var movement = products.changeStock(id, actor, body.type().name(), previous, (int) next, reason);
        BusinessEvents.inventoryAdjusted(id, movement.id());
        return movement;
    }

    AdminProductRepository.Page<AdminProductRepository.Movement> history(long id, int page, int size) {
        pagination(page, size);
        if (!products.exists(id)) throw missing();
        return products.history(id, page, size);
    }

    private void pagination(int page, int size) {
        if (page < 0 || size < 1 || size > 100) throw bad("Provide a valid page and a page size from 1 to 100.");
    }

    private int wholeNumber(BigDecimal value, int minimum, String field) {
        if (value == null || value.stripTrailingZeros().scale() > 0
                || value.compareTo(BigDecimal.valueOf(minimum)) < 0
                || value.compareTo(BigDecimal.valueOf(Integer.MAX_VALUE)) > 0) {
            throw bad(field + " must be a whole number from " + minimum + " to " + Integer.MAX_VALUE + ".");
        }
        return value.intValueExact();
    }

    private String required(String value, int limit, String field) {
        if (value == null || value.isBlank() || value.strip().length() > limit) {
            throw bad(field + " is required and must be at most " + limit + " characters.");
        }
        return value.strip();
    }

    private ResponseStatusException bad(String reason) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason); }
    private ResponseStatusException missing() { return new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found."); }

    enum MovementType { ADD, REDUCE, ADJUST }
}
