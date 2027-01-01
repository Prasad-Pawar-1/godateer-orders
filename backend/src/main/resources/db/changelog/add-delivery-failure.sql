ALTER TABLE public.orders DROP CONSTRAINT orders_status_check;
ALTER TABLE public.orders ADD CONSTRAINT orders_status_check CHECK (
    status IN ('PLACED', 'CONFIRMED', 'PREPARING', 'OUT_FOR_DELIVERY', 'DELIVERED', 'CANCELLED', 'DELIVERY_FAILED')
);
ALTER TABLE public.order_status_history ADD CONSTRAINT failed_delivery_reason_required
    CHECK (new_status <> 'DELIVERY_FAILED' OR nullif(btrim(reason), '') IS NOT NULL);

CREATE TABLE public.failed_delivery_items (
    order_id BIGINT NOT NULL,
    product_id BIGINT NOT NULL,
    sellable INTEGER NOT NULL CHECK (sellable >= 0),
    unsellable INTEGER NOT NULL CHECK (unsellable >= 0),
    PRIMARY KEY (order_id, product_id),
    FOREIGN KEY (order_id, product_id) REFERENCES public.order_items(order_id, product_id)
);
