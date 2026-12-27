ALTER TABLE public.products
    ALTER COLUMN price_paise TYPE NUMERIC(10,0),
    ADD CONSTRAINT products_positive_price CHECK (price_paise > 0 AND price_paise <= 2147483647),
    ADD COLUMN stock_quantity INTEGER NOT NULL DEFAULT 0 CHECK (stock_quantity >= 0),
    ADD COLUMN created_at TIMESTAMPTZ NOT NULL DEFAULT statement_timestamp(),
    ADD COLUMN updated_at TIMESTAMPTZ NOT NULL DEFAULT statement_timestamp();

CREATE TABLE public.stock_movements (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    product_id BIGINT NOT NULL REFERENCES public.products(id),
    movement_type VARCHAR(10) NOT NULL CHECK (movement_type IN ('ADD', 'REDUCE', 'ADJUST')),
    quantity_change INTEGER NOT NULL CHECK (quantity_change <> 0),
    previous_quantity INTEGER NOT NULL CHECK (previous_quantity >= 0),
    resulting_quantity INTEGER NOT NULL CHECK (resulting_quantity >= 0),
    reason VARCHAR(500) NOT NULL CHECK (btrim(reason) <> ''),
    actor_id BIGINT NOT NULL REFERENCES public.customer_accounts(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT statement_timestamp(),
    CHECK (resulting_quantity::BIGINT - previous_quantity = quantity_change),
    CHECK (movement_type = 'ADJUST' OR (movement_type = 'ADD' AND quantity_change > 0)
        OR (movement_type = 'REDUCE' AND quantity_change < 0))
);
CREATE INDEX stock_movements_product_history ON public.stock_movements (product_id, id DESC);
