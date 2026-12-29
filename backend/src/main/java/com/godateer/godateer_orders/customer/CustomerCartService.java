package com.godateer.godateer_orders.customer;

import java.math.BigDecimal;
import java.util.List;

import com.godateer.godateer_orders.observability.BusinessEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import static com.godateer.godateer_orders.customer.CustomerManagementService.*;

@Service
class CustomerCartService {
    private static final Logger LOG = LoggerFactory.getLogger(CustomerCartService.class);
    private static final int MAX_ITEMS = 100;
    private static final int MAX_PACKETS = 10_000;
    private final JdbcClient jdbc;
    private final CustomerManagementRepository accounts;

    CustomerCartService(JdbcClient jdbc, CustomerManagementRepository accounts) {
        this.jdbc = jdbc;
        this.accounts = accounts;
    }

    Cart cart(long owner) {
        var items = jdbc.sql("""
                SELECT p.id AS product_id, p.sku, p.name, p.pack_weight_grams, p.price_paise, p.stock_quantity,
                    p.active, c.quantity, c.accepted_price_paise <> p.price_paise AS price_changed,
                    p.price_paise * c.quantity AS subtotal_paise
                FROM public.customer_cart_items c JOIN public.products p ON p.id = c.product_id
                WHERE c.customer_id = :owner ORDER BY p.id
                """).param("owner", owner).query(Item.class).list();
        long total = items.stream().mapToLong(Item::subtotalPaise).sum();
        long count = items.stream().mapToLong(Item::quantity).sum();
        return new Cart(items, count, total, !items.isEmpty() && items.stream()
                .allMatch(item -> item.active() && !item.priceChanged() && item.quantity() <= item.stockQuantity()));
    }

    @Transactional
    public Cart change(AuthenticatedAccount actor, long id, BigDecimal requested, boolean increment, Integer expectedPrice) {
        if (requested == null || requested.signum() <= 0 || requested.stripTrailingZeros().scale() > 0
                || requested.compareTo(BigDecimal.valueOf(MAX_PACKETS)) > 0) {
            throw bad("Enter a whole number from 1 to 10,000 packets.");
        }
        lock(actor);
        var product = jdbc.sql("""
                SELECT stock_quantity, price_paise, active FROM public.products WHERE id = :id FOR SHARE
                """).param("id", id).query(Stock.class).optional().orElseThrow(CustomerManagementService::notFound);
        if (!product.active()) throw availabilityConflict("This product is no longer available.");
        if (!increment && (expectedPrice == null || expectedPrice != product.pricePaise())) {
            throw conflict("The price changed again. Refresh the cart before accepting the current price.");
        }
        var existing = jdbc.sql("""
                SELECT quantity FROM public.customer_cart_items WHERE customer_id = :owner AND product_id = :id
                """).param("owner", actor.id()).param("id", id).query(Integer.class).optional();
        if (!increment && existing.isEmpty()) throw notFound();
        int distinctItems = existing.isEmpty() ? cartSize(actor.id()) : -1;
        if (distinctItems >= MAX_ITEMS) throw conflict("The cart has reached its item limit.");
        long quantity = requested.intValueExact() + (increment ? (long) existing.orElse(0) : 0);
        if (quantity > MAX_PACKETS) throw conflict("The cart allows up to 10,000 packets per SKU.");
        if (quantity > product.stockQuantity()) throw availabilityConflict("The requested quantity exceeds available stock.");
        jdbc.sql("""
                INSERT INTO public.customer_cart_items (customer_id, product_id, quantity, accepted_price_paise)
                VALUES (:owner, :id, :quantity, :price)
                ON CONFLICT (customer_id, product_id) DO UPDATE SET quantity = EXCLUDED.quantity,
                    accepted_price_paise = CASE WHEN :increment THEN customer_cart_items.accepted_price_paise
                        ELSE EXCLUDED.accepted_price_paise END
                """).param("owner", actor.id()).param("id", id).param("quantity", (int) quantity)
                .param("price", product.pricePaise()).param("increment", increment).update();
        if (distinctItems == 0) BusinessEvents.committed("cart_started", "account", actor.id());
        return cart(actor.id());
    }

    @Transactional
    public Cart remove(AuthenticatedAccount actor, Long product) {
        lock(actor);
        String sql = "DELETE FROM public.customer_cart_items WHERE customer_id = :owner";
        int removed = product == null ? jdbc.sql(sql).param("owner", actor.id()).update()
                : jdbc.sql(sql + " AND product_id = :product").param("owner", actor.id()).param("product", product).update();
        if (product == null && removed > 0) BusinessEvents.committed("cart_cleared", "account", actor.id());
        return cart(actor.id());
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Checkout checkout(long owner, Long selected) {
        var cart = cart(owner);
        var addresses = jdbc.sql("""
                SELECT a.id, a.label, a.recipient_name, a.contact_number, a.line1, a.line2, a.landmark,
                    a.locality, a.district, a.state, a.pin_code, a.is_default,
                    coalesce(p.enabled, false) AS serviceable
                FROM public.customer_addresses a LEFT JOIN public.serviceable_pins p USING (pin_code)
                WHERE a.customer_id = :owner ORDER BY a.is_default DESC, a.id
                """).param("owner", owner).query(CheckoutAddress.class).list();
        var address = selected == null
                ? addresses.stream().filter(a -> a.isDefault() && a.serviceable()).findFirst().orElse(null)
                : addresses.stream().filter(a -> a.id() == selected).findFirst().orElseThrow(CustomerManagementService::notFound);
        boolean ready = cart.valid() && address != null && address.serviceable();
        if (selected != null && ready) LOG.info("business_event action=checkout_ready account_id={}", owner);
        return new Checkout(cart, addresses, address == null ? null : address.id(), 0, cart.totalPaise(), ready);
    }

    private int cartSize(long owner) {
        return jdbc.sql("SELECT count(*) FROM public.customer_cart_items WHERE customer_id = :owner")
                .param("owner", owner).query(Integer.class).single();
    }

    private void lock(AuthenticatedAccount actor) {
        accounts.lockCurrent(actor).orElseThrow(CustomerManagementService::unauthorized);
    }

    private ResponseStatusException availabilityConflict(String detail) {
        var failure = conflict(detail);
        failure.getBody().setProperty("code", "AVAILABILITY_CHANGED");
        return failure;
    }

    record Stock(int stockQuantity, int pricePaise, boolean active) {}
    record Item(long productId, String sku, String name, int packWeightGrams, int pricePaise, int stockQuantity,
            boolean active, int quantity, boolean priceChanged, long subtotalPaise) {}
    record Cart(List<Item> items, long count, long totalPaise, boolean valid) {}
    record CheckoutAddress(long id, String label, String recipientName, String contactNumber, String line1, String line2,
            String landmark, String locality, String district, String state, String pinCode, boolean isDefault, boolean serviceable) {}
    record Checkout(Cart cart, List<CheckoutAddress> addresses, Long selectedAddressId, long deliveryPaise,
            long totalPaise, boolean ready) {
        @com.fasterxml.jackson.annotation.JsonProperty("revision")
        public String revision() { return ready ? CheckoutRevision.of(this) : null; }
    }
}
