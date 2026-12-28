package com.godateer.godateer_orders.customer;

import java.util.List;
import com.godateer.godateer_orders.observability.BusinessEvents;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

import static com.godateer.godateer_orders.customer.CustomerManagementService.*;

@RestController
@RequestMapping("/api/admin/serviceable-pins")
class ServiceablePinController {
    private final JdbcClient jdbc;
    ServiceablePinController(JdbcClient jdbc) { this.jdbc = jdbc; }

    @GetMapping
    ResponseEntity<Page> list(@RequestParam(defaultValue = "0") int page) {
        if (page < 0) throw bad("Invalid page.");
        var items = jdbc.sql("SELECT id, pin_code, enabled FROM public.serviceable_pins ORDER BY pin_code LIMIT 21 OFFSET :offset")
                .param("offset", (long) page * 20).query(Pin.class).list();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new Page(items.stream().limit(20).toList(), items.size() > 20));
    }

    @PostMapping
    ResponseEntity<Pin> create(@RequestBody Input body) {
        if (body.pinCode() == null || !body.pinCode().matches("[1-9][0-9]{5}")) throw bad("Enter a valid six-digit PIN code.");
        var pin = jdbc.sql("""
                INSERT INTO public.serviceable_pins(pin_code) VALUES (:pin)
                ON CONFLICT (pin_code) DO NOTHING RETURNING id, pin_code, enabled
                """).param("pin", body.pinCode()).query(Pin.class).optional()
                .orElseThrow(() -> conflict("This PIN code is already listed."));
        BusinessEvents.committed("serviceable_pin_created", "pin", pin.id());
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(pin);
    }

    @PatchMapping("/{id}")
    ResponseEntity<Void> toggle(@PathVariable long id, @RequestBody Status body) {
        if (body.enabled() == null || !body.enabled().isBoolean()) throw bad("Provide a boolean enabled value.");
        boolean enabled = body.enabled().booleanValue();
        int changed = jdbc.sql("UPDATE public.serviceable_pins SET enabled = :enabled WHERE id = :id AND enabled <> :enabled")
                .param("id", id).param("enabled", enabled).update();
        if (changed > 0) BusinessEvents.committed(enabled ? "serviceable_pin_enabled" : "serviceable_pin_disabled", "pin", id);
        else if (!jdbc.sql("SELECT EXISTS (SELECT 1 FROM public.serviceable_pins WHERE id = :id)")
                .param("id", id).query(Boolean.class).single()) throw notFound();
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ProblemDetail> problem(ResponseStatusException failure) {
        return ResponseEntity.status(failure.getStatusCode()).cacheControl(CacheControl.noStore()).body(failure.getBody());
    }

    record Pin(long id, String pinCode, boolean enabled) {}
    record Page(List<Pin> items, boolean hasNext) {}
    record Input(String pinCode) {}
    record Status(JsonNode enabled) {}
}
