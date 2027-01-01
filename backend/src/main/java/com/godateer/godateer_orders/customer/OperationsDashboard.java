package com.godateer.godateer_orders.customer;

import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class OperationsDashboardController {
    private final OperationsDashboard dashboard;

    OperationsDashboardController(OperationsDashboard dashboard) { this.dashboard = dashboard; }

    @GetMapping("/api/admin/dashboard")
    ResponseEntity<OperationsDashboard.View> overview() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(dashboard.overview());
    }
}

@Service
class OperationsDashboard {
    private final JdbcClient jdbc;
    private final int threshold;

    OperationsDashboard(JdbcClient jdbc, @Value("${app.catalogue.low-stock-threshold:5}") int threshold) {
        this.jdbc = jdbc;
        this.threshold = threshold;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public View overview() {
        var metrics = jdbc.sql("""
                WITH delivered_customers AS (
                    SELECT customer_id, count(*) AS completed FROM public.orders
                    WHERE status = 'DELIVERED' GROUP BY customer_id
                ), stock AS (
                    SELECT count(*) FILTER (WHERE stock_quantity BETWEEN 1 AND :threshold) AS low_stock,
                        count(*) FILTER (WHERE stock_quantity = 0) AS out_of_stock
                    FROM public.products WHERE active
                )
                SELECT (SELECT count(*) FROM public.customer_accounts WHERE role = 'CUSTOMER') AS registered_customers,
                    count(*) AS total_orders, count(*) FILTER (WHERE status = 'PLACED') AS awaiting_confirmation,
                    count(*) FILTER (WHERE status IN ('CONFIRMED','PREPARING','OUT_FOR_DELIVERY')) AS active_orders,
                    count(*) FILTER (WHERE status = 'DELIVERED') AS delivered_orders,
                    count(*) FILTER (WHERE status = 'CANCELLED') AS cancelled_orders,
                    count(*) FILTER (WHERE status = 'DELIVERY_FAILED') AS failed_orders,
                    coalesce(sum(total_paise) FILTER (WHERE status = 'DELIVERED' AND payment_status = 'COLLECTED'), 0) AS revenue_paise,
                    (SELECT low_stock FROM stock) AS low_stock_skus, (SELECT out_of_stock FROM stock) AS out_of_stock_skus,
                    (SELECT count(*) FROM delivered_customers) AS completed_customers,
                    (SELECT count(*) FROM delivered_customers WHERE completed >= 2) AS repeat_customers
                FROM public.orders
                """).param("threshold", threshold).query(Metrics.class).single();
        var recent = jdbc.sql("""
                SELECT id, order_number, status, total_paise, created_at FROM public.orders
                ORDER BY created_at DESC, id DESC LIMIT 5
                """).query(RecentOrder.class).list();
        return new View(metrics, recent, threshold);
    }

    record View(Metrics metrics, List<RecentOrder> recentOrders, int lowStockThreshold) {}
    record Metrics(long registeredCustomers, long totalOrders, long awaitingConfirmation, long activeOrders,
            long deliveredOrders, long cancelledOrders, long failedOrders, long revenuePaise, long lowStockSkus,
            long outOfStockSkus, long completedCustomers, long repeatCustomers) {}
    record RecentOrder(long id, String orderNumber, String status, long totalPaise, OffsetDateTime createdAt) {}
}
