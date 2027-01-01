package com.godateer.godateer_orders.customer;

import java.time.OffsetDateTime;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

import com.godateer.godateer_orders.observability.BusinessEvents;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static com.godateer.godateer_orders.customer.CustomerManagementService.*;

@Service
class OrderService {
    private static final JsonMapper JSON = new JsonMapper();
    private static final String SUMMARY = "id, order_number, status, payment_method, payment_status, subtotal_paise, delivery_paise, total_paise, created_at, customer_name";
    private final JdbcClient jdbc;
    private final CustomerManagementRepository accounts;
    private final CustomerCartService carts;
    private final OrderNotifications notifications;

    OrderService(JdbcClient jdbc, CustomerManagementRepository accounts, CustomerCartService carts, OrderNotifications notifications) {
        this.jdbc = jdbc;
        this.accounts = accounts;
        this.carts = carts;
        this.notifications = notifications;
    }

    @Transactional
    public Detail place(AuthenticatedAccount actor, UUID key, long address, String revision) {
        if (key == null || address <= 0 || revision == null || !revision.matches("[a-f0-9]{64}")) throw bad("Review checkout before placing an order.");
        var account = accounts.lockCurrent(actor).orElseThrow(CustomerManagementService::unauthorized);
        var replay = jdbc.sql("""
                SELECT id, address_id, checkout_revision FROM public.orders WHERE customer_id = :owner AND request_key = :key
                """).param("owner", actor.id()).param("key", key).query(Replay.class).optional();
        if (replay.isPresent()) {
            var previous = replay.get();
            if (previous.addressId() != address || !previous.checkoutRevision().equals(revision)) {
                throw conflict("This request key was already used for different checkout details.");
            }
            return detail(previous.id(), actor.id(), false);
        }

        jdbc.sql("""
                SELECT p.id FROM public.products p JOIN public.customer_cart_items c ON p.id = c.product_id
                WHERE c.customer_id = :owner ORDER BY p.id FOR UPDATE OF p
                """).param("owner", actor.id()).query(Long.class).list();
        // The customer lock protects the saved address and cart. Hold the PIN row through commit as well.
        jdbc.sql("""
                SELECT p.id FROM public.serviceable_pins p JOIN public.customer_addresses a USING (pin_code)
                WHERE a.id = :address AND a.customer_id = :owner FOR SHARE OF p
                """).param("address", address).param("owner", actor.id()).query(Long.class).optional();
        var checkout = carts.checkout(actor.id(), address);
        if (!checkout.ready() || !CheckoutRevision.of(checkout).equals(revision)) {
            throw conflict("Checkout changed. Review current prices, quantities and delivery availability before retrying.");
        }
        var snapshot = checkout.addresses().stream().filter(item -> item.id() == address).findFirst().orElseThrow();
        long id = jdbc.sql("""
                INSERT INTO public.orders (order_number, customer_id, request_key, checkout_revision, address_id,
                    address_snapshot, customer_name, customer_email, status, subtotal_paise, total_paise)
                VALUES (concat('GO-', nextval('public.order_numbers')), :owner, :key, :revision, :address,
                    CAST(:snapshot AS jsonb), :name, :email, 'PLACED', :total, :total) RETURNING id
                """).param("owner", actor.id()).param("key", key).param("revision", revision).param("address", address)
                .param("snapshot", JSON.writeValueAsString(snapshot)).param("name", actor.name()).param("email", account.email())
                .param("total", checkout.totalPaise()).query(Long.class).single();
        jdbc.sql("""
                INSERT INTO public.order_items (order_id, product_id, sku, name, pack_weight_grams, quantity, unit_price_paise, subtotal_paise)
                SELECT :order, p.id, p.sku, p.name, p.pack_weight_grams, c.quantity, p.price_paise, c.quantity * p.price_paise
                FROM public.customer_cart_items c JOIN public.products p ON p.id = c.product_id WHERE c.customer_id = :owner
                """).param("order", id).param("owner", actor.id()).update();
        moveStock(id, actor.id(), false);
        jdbc.sql("DELETE FROM public.customer_cart_items WHERE customer_id = :owner").param("owner", actor.id()).update();
        history(id, actor.id(), null, "PLACED", null);
        var order = detail(id, actor.id(), false);
        BusinessEvents.committed("order_placed", "order", id);
        notifications.afterCommit(id, order.summary().orderNumber(), "PLACED", account.email());
        notifications.staffAfterCommit(id, order);
        return order;
    }

    Page list(long actor, boolean staff, String query, String status, LocalDate from, LocalDate to, int page, String direction) {
        if (page < 0 || query.length() > 254 || !List.of("asc", "desc").contains(direction)
                || (!status.isEmpty() && !List.of("PLACED","CONFIRMED","PREPARING","OUT_FOR_DELIVERY","DELIVERED","CANCELLED","DELIVERY_FAILED").contains(status))
                || (from != null && to != null && from.isAfter(to))) throw bad("Check order filters.");
        String filter = """
                FROM public.orders WHERE (:staff OR customer_id = :actor)
                    AND (:status = '' OR status = :status)
                    AND (:from = '' OR created_at >= cast(nullif(:from, '') AS date))
                    AND (:to = '' OR created_at < cast(nullif(:to, '') AS date) + interval '1 day')
                    AND (:query = '' OR strpos(lower(order_number), lower(:query)) > 0
                        OR strpos(lower(customer_name), lower(:query)) > 0 OR strpos(lower(customer_email), lower(:query)) > 0)
                """;
        var items = jdbc.sql("SELECT " + SUMMARY + " " + filter + " ORDER BY created_at "
                + ("asc".equals(direction) ? "ASC" : "DESC") + ", id LIMIT 21 OFFSET :offset")
                .param("staff", staff).param("actor", actor).param("status", status).param("query", query)
                .param("from", from == null ? "" : from.toString()).param("to", to == null ? "" : to.toString())
                .param("offset", (long) page * 20).query(Summary.class).list();
        return new Page(items.stream().limit(20).toList(), items.size() > 20);
    }

    Detail detail(long id, long actor, boolean staff) {
        var summary = jdbc.sql("SELECT " + SUMMARY + " FROM public.orders WHERE id = :id AND (:staff OR customer_id = :actor)")
                .param("id", id).param("staff", staff).param("actor", actor).query(Summary.class).optional()
                .orElseThrow(CustomerManagementService::notFound);
        var items = jdbc.sql("""
                SELECT sku, name, pack_weight_grams, quantity, unit_price_paise, subtotal_paise
                FROM public.order_items WHERE order_id = :id ORDER BY product_id
                """).param("id", id).query(Item.class).list();
        var history = jdbc.sql("""
                SELECT previous_status, new_status,
                    CASE WHEN :staff OR new_status <> 'DELIVERY_FAILED' THEN reason END AS reason,
                    CASE WHEN :staff THEN actor_id END AS actor_id, created_at FROM public.order_status_history
                WHERE order_id = :id ORDER BY id
                """).param("id", id).param("staff", staff).query(StatusEvent.class).list();
        var address = jdbc.sql("SELECT address_snapshot::text FROM public.orders WHERE id = :id")
                .param("id", id).query(String.class).single();
        var returns = staff && "DELIVERY_FAILED".equals(summary.status()) ? jdbc.sql("""
                SELECT i.sku, r.sellable, r.unsellable FROM public.failed_delivery_items r
                JOIN public.order_items i USING (order_id, product_id)
                WHERE r.order_id = :order ORDER BY r.product_id
                """).param("order", id).query(OrderController.ReturnItem.class).list() : List.<OrderController.ReturnItem>of();
        return new Detail(summary, items, JSON.readTree(address), history, returns);
    }

    @Transactional
    public Detail transition(long id, AuthenticatedAccount actor, boolean staff, OrderController.Transition input) {
        var order = jdbc.sql("""
                SELECT status, customer_id, order_number FROM public.orders WHERE id = :id AND (:staff OR customer_id = :actor) FOR UPDATE
                """).param("id", id).param("staff", staff).param("actor", actor.id()).query(Locked.class).optional()
                .orElseThrow(CustomerManagementService::notFound);
        if (!order.status().equals(input.expectedStatus())) throw conflict("Order status changed. Refresh and try again.");
        boolean cancel = "CANCELLED".equals(input.status());
        boolean failed = "DELIVERY_FAILED".equals(input.status());
        boolean allowed = cancel ? (staff ? List.of("PLACED","CONFIRMED","PREPARING").contains(order.status()) : "PLACED".equals(order.status()))
                : staff && switch (order.status()) {
                    case "PLACED" -> "CONFIRMED".equals(input.status());
                    case "CONFIRMED" -> "PREPARING".equals(input.status());
                    case "PREPARING" -> "OUT_FOR_DELIVERY".equals(input.status());
                    case "OUT_FOR_DELIVERY" -> "DELIVERED".equals(input.status()) || failed;
                    default -> false;
                };
        if (!allowed) throw conflict("This order cannot move to that status.");
        boolean delivered = "DELIVERED".equals(input.status());
        if (delivered && !Boolean.TRUE.equals(input.cashCollected())) throw bad("Confirm cash collection before completing delivery.");
        if (failed && Boolean.TRUE.equals(input.cashCollected())) throw bad("Failed delivery cannot record cash collection.");
        String reason = cancel ? required(input.reason(), 500, "Cancellation reason")
                : failed ? required(input.reason(), 500, "Failure reason") : null;
        if (cancel) moveStock(id, actor.id(), true);
        if (failed) reconcileFailedDelivery(id, actor.id(), input.returns());
        jdbc.sql("""
                UPDATE public.orders SET status = :status, payment_status = :payment, updated_at = clock_timestamp() WHERE id = :id
                """).param("status", input.status()).param("payment", delivered ? "COLLECTED" : "PENDING").param("id", id).update();
        history(id, actor.id(), order.status(), input.status(), reason);
        BusinessEvents.committed(failed ? "order_delivery_failed" : cancel ? "order_cancelled" : "order_status_changed", "order", id);
        if (cancel || delivered || failed) {
            jdbc.sql("SELECT email FROM public.customer_accounts WHERE id = :id AND email_verified_at IS NOT NULL")
                    .param("id", order.customerId()).query(String.class).optional()
                    .ifPresent(email -> notifications.afterCommit(id, order.orderNumber(), input.status(), email));
        }
        return detail(id, actor.id(), staff);
    }

    private void reconcileFailedDelivery(long order, long actor, List<OrderController.ReturnInput> returns) {
        var items = jdbc.sql("""
                SELECT i.sku, i.quantity FROM public.order_items i JOIN public.products p ON p.id = i.product_id
                WHERE i.order_id = :order ORDER BY i.product_id FOR UPDATE OF p
                """).param("order", order).query(ReturnLine.class).list();
        if (returns == null || returns.size() != items.size()) throw bad("Record packet counts for every ordered SKU.");
        var bySku = new HashMap<String, OrderController.ReturnInput>();
        for (var item : returns) {
            if (item == null || item.sku() == null || bySku.putIfAbsent(item.sku(), item) != null) {
                throw bad("Record packet counts once for each ordered SKU.");
            }
        }
        var validated = new ArrayList<OrderController.ReturnItem>(items.size());
        for (var line : items) {
            var received = bySku.get(line.sku());
            if (received == null) throw bad("Record packet counts once for each ordered SKU.");
            int sellable = packetCount(received.sellable());
            int unsellable = packetCount(received.unsellable());
            if ((long) sellable + unsellable != line.quantity()) {
                throw bad("Sellable and unsellable packet counts must add up to the ordered quantity for every SKU.");
            }
            validated.add(new OrderController.ReturnItem(line.sku(), sellable, unsellable));
        }
        jdbc.sql("""
                INSERT INTO public.failed_delivery_items (order_id, product_id, sellable, unsellable)
                SELECT i.order_id, i.product_id, r.sellable, r.unsellable
                FROM jsonb_to_recordset(CAST(:returns AS jsonb)) AS r(sku text, sellable int, unsellable int)
                JOIN public.order_items i ON i.order_id = :order AND i.sku = r.sku
                """).param("order", order).param("returns", JSON.writeValueAsString(validated)).update();
        var movements = jdbc.sql("""
                INSERT INTO public.stock_movements(product_id, actor_id, movement_type, quantity_change,
                    previous_quantity, resulting_quantity, reason)
                SELECT p.id, :actor, 'ADD', r.sellable, p.stock_quantity,
                    p.stock_quantity + r.sellable, :reason
                FROM public.failed_delivery_items r JOIN public.products p ON p.id = r.product_id
                WHERE r.order_id = :order AND r.sellable > 0
                RETURNING id, product_id
                """).param("actor", actor).param("order", order).param("reason", "Sellable returns from failed order " + order)
                .query(Movement.class).list();
        jdbc.sql("""
                UPDATE public.products p SET stock_quantity = p.stock_quantity + r.sellable, updated_at = clock_timestamp()
                FROM public.failed_delivery_items r WHERE r.order_id = :order AND r.sellable > 0 AND p.id = r.product_id
                """).param("order", order).update();
        movements.forEach(movement -> BusinessEvents.inventoryAdjusted(movement.productId(), movement.id()));
    }

    private int packetCount(JsonNode value) {
        if (value == null || !value.isIntegralNumber() || !value.canConvertToInt() || value.intValue() < 0) {
            throw bad("Enter nonnegative whole packet counts.");
        }
        return value.intValue();
    }

    private void moveStock(long order, long actor, boolean restore) {
        if (restore) jdbc.sql("""
                SELECT p.id FROM public.products p JOIN public.order_items i ON p.id = i.product_id
                WHERE i.order_id = :order ORDER BY p.id FOR UPDATE OF p
                """).param("order", order).query(Long.class).list();
        // Write the ledger from the locked balances before applying the same deltas.
        var movements = jdbc.sql("""
                INSERT INTO public.stock_movements(product_id, actor_id, movement_type, quantity_change,
                    previous_quantity, resulting_quantity, reason)
                SELECT p.id, :actor, :type, :sign * i.quantity, p.stock_quantity,
                    p.stock_quantity + :sign * i.quantity, :reason
                FROM public.products p JOIN public.order_items i ON p.id = i.product_id WHERE i.order_id = :order
                RETURNING id, product_id
                """).param("actor", actor).param("order", order).param("type", restore ? "ADD" : "REDUCE")
                .param("sign", restore ? 1 : -1).param("reason", (restore ? "Cancelled order " : "Placed order ") + order)
                .query(Movement.class).list();
        jdbc.sql("""
                UPDATE public.products p SET stock_quantity = p.stock_quantity + :sign * i.quantity, updated_at = clock_timestamp()
                FROM public.order_items i WHERE p.id = i.product_id AND i.order_id = :order
                """).param("sign", restore ? 1 : -1).param("order", order).update();
        movements.forEach(movement -> BusinessEvents.inventoryAdjusted(movement.productId(), movement.id()));
    }

    private void history(long order, long actor, String previous, String status, String reason) {
        jdbc.sql("""
                INSERT INTO public.order_status_history (order_id, actor_id, previous_status, new_status, reason)
                VALUES (:order, :actor, :previous, :status, :reason)
                """).param("order", order).param("actor", actor).param("previous", previous, java.sql.Types.VARCHAR)
                .param("status", status).param("reason", reason, java.sql.Types.VARCHAR).update();
    }

    record Replay(long id, long addressId, String checkoutRevision) {}
    record Locked(String status, long customerId, String orderNumber) {}
    record Movement(long id, long productId) {}
    record ReturnLine(String sku, int quantity) {}
    record Summary(long id, String orderNumber, String status, String paymentMethod, String paymentStatus,
            long subtotalPaise, long deliveryPaise, long totalPaise, OffsetDateTime createdAt, String customerName) {}
    record Item(String sku, String name, int packWeightGrams, int quantity, long unitPricePaise, long subtotalPaise) {}
    record StatusEvent(String previousStatus, String newStatus, String reason, Long actorId, OffsetDateTime createdAt) {}
    record Detail(Summary summary, List<Item> items, JsonNode address, List<StatusEvent> history,
            List<OrderController.ReturnItem> returns) {}
    record Page(List<Summary> items, boolean hasNext) {}
}
