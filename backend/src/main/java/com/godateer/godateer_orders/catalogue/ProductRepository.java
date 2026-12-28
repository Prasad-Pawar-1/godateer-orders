package com.godateer.godateer_orders.catalogue;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class ProductRepository {
    private final JdbcClient jdbc;
    private final int lowStockThreshold;

    ProductRepository(JdbcClient jdbc, @Value("${app.catalogue.low-stock-threshold:5}") int lowStockThreshold) {
        this.jdbc = jdbc;
        if (lowStockThreshold < 0) throw new IllegalArgumentException("Low-stock threshold must be nonnegative.");
        this.lowStockThreshold = lowStockThreshold;
    }

    List<ProductResponse> findActive() {
        return jdbc.sql("""
                SELECT id, sku, slug, name, description, pack_weight_grams, price_paise,
                    stock_quantity > 0 AS in_stock,
                    CASE WHEN stock_quantity BETWEEN 1 AND :threshold THEN stock_quantity END AS low_stock_packets
                FROM public.products
                WHERE active
                ORDER BY id
                """).param("threshold", lowStockThreshold).query((row, index) -> new ProductResponse(
                        row.getLong("id"), row.getString("sku"), row.getString("slug"), row.getString("name"),
                        row.getString("description"), row.getInt("pack_weight_grams"), row.getInt("price_paise"),
                        row.getBoolean("in_stock"), row.getObject("low_stock_packets", Integer.class)))
                .list();
    }
}
