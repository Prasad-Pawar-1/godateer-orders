package com.godateer.godateer_orders.catalogue;

import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class ProductRepository {
    private final JdbcClient jdbc;

    ProductRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<ProductResponse> findActive() {
        return jdbc.sql("""
                SELECT id, sku, slug, name, description, pack_weight_grams, price_paise, stock_quantity
                FROM public.products
                WHERE active
                ORDER BY id
                """).query((row, index) -> new ProductResponse(
                        row.getLong("id"), row.getString("sku"), row.getString("slug"), row.getString("name"),
                        row.getString("description"), row.getInt("pack_weight_grams"), row.getInt("price_paise"),
                        row.getInt("stock_quantity") > 0))
                .list();
    }
}
