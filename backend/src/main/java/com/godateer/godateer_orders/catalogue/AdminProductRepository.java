package com.godateer.godateer_orders.catalogue;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class AdminProductRepository {
    private static final String COLUMNS = """
            id, sku, slug, name, description, pack_weight_grams, price_paise, active, stock_quantity,
            created_at, updated_at
            """;
    private final JdbcClient jdbc;

    AdminProductRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Page<Product> list(String query, String status, String order, int page, int size) {
        String filter = """
                FROM public.products
                WHERE (:query = '' OR strpos(lower(name), lower(:query)) > 0
                    OR strpos(lower(sku), lower(:query)) > 0)
                  AND (:status = '' OR active = (:status = 'ACTIVE'))
                """;
        var items = jdbc.sql("SELECT " + COLUMNS + filter + " ORDER BY " + order + ", id LIMIT :size OFFSET :offset")
                .param("query", query).param("status", status).param("size", size).param("offset", (long) page * size)
                .query(Product.class).list();
        long total = jdbc.sql("SELECT count(*) " + filter).param("query", query).param("status", status)
                .query(Long.class).single();
        return new Page<>(items, page, size, total);
    }

    Product create(String sku, String slug, int weight, ProductValues values) {
        return bind(jdbc.sql("""
                INSERT INTO public.products (sku, slug, name, description, pack_weight_grams, price_paise, active)
                VALUES (:sku, :slug, :name, :description, :weight, :price, :active)
                RETURNING
                """ + COLUMNS).param("sku", sku).param("slug", slug).param("weight", weight), values)
                .query(Product.class).single();
    }

    Optional<EditState> lockEditState(long id) {
        return jdbc.sql("""
                SELECT pack_weight_grams, price_paise, active FROM public.products WHERE id = :id FOR UPDATE
                """).param("id", id).query(EditState.class).optional();
    }

    Optional<Product> update(long id, ProductValues values) {
        return bind(jdbc.sql("""
                UPDATE public.products SET name = :name, description = :description,
                    price_paise = :price, active = :active, updated_at = statement_timestamp()
                WHERE id = :id RETURNING
                """ + COLUMNS).param("id", id), values)
                .query(Product.class).optional();
    }

    private JdbcClient.StatementSpec bind(JdbcClient.StatementSpec sql, ProductValues values) {
        return sql.param("name", values.name()).param("description", values.description())
                .param("price", values.pricePaise()).param("active", values.active());
    }

    Optional<Integer> lockStock(long id) {
        return jdbc.sql("SELECT stock_quantity FROM public.products WHERE id = :id FOR UPDATE")
                .param("id", id).query(Integer.class).optional();
    }

    boolean exists(long id) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM public.products WHERE id = :id)")
                .param("id", id).query(Boolean.class).single();
    }

    Movement changeStock(long id, long actor, String type, int previous, int next, String reason) {
        jdbc.sql("""
                UPDATE public.products SET stock_quantity = :next, updated_at = statement_timestamp() WHERE id = :id
                """).param("next", next).param("id", id).update();
        return jdbc.sql("""
                INSERT INTO public.stock_movements
                    (product_id, actor_id, movement_type, quantity_change, previous_quantity, resulting_quantity, reason)
                VALUES (:id, :actor, :type, :delta, :previous, :next, :reason)
                RETURNING id, actor_id, movement_type, quantity_change, previous_quantity, resulting_quantity, reason, created_at
                """).param("id", id).param("actor", actor).param("type", type).param("delta", next - previous)
                .param("previous", previous).param("next", next).param("reason", reason).query(Movement.class).single();
    }

    Page<Movement> history(long id, int page, int size) {
        var items = jdbc.sql("""
                SELECT id, actor_id, movement_type, quantity_change, previous_quantity, resulting_quantity, reason, created_at
                FROM public.stock_movements WHERE product_id = :id ORDER BY id DESC LIMIT :size OFFSET :offset
                """).param("id", id).param("size", size).param("offset", (long) page * size).query(Movement.class).list();
        long total = jdbc.sql("SELECT count(*) FROM public.stock_movements WHERE product_id = :id")
                .param("id", id).query(Long.class).single();
        return new Page<>(items, page, size, total);
    }

    record EditState(int packWeightGrams, int pricePaise, boolean active) {}
    record ProductValues(String name, String description, BigDecimal pricePaise, boolean active) {}
    record Product(long id, String sku, String slug, String name, String description, int packWeightGrams,
            int pricePaise, boolean active, int stockQuantity, OffsetDateTime createdAt, OffsetDateTime updatedAt) {}
    record Movement(long id, long actorId, String movementType, int quantityChange, int previousQuantity,
            int resultingQuantity, String reason, OffsetDateTime createdAt) {}
    record Page<T>(List<T> items, int page, int size, long total) {}
}
