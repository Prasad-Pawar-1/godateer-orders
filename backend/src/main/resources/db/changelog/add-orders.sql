CREATE SEQUENCE public.order_numbers START 10001;

CREATE TABLE public.orders (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    order_number VARCHAR(40) NOT NULL UNIQUE,
    customer_id BIGINT NOT NULL REFERENCES public.customer_accounts(id),
    request_key UUID NOT NULL,
    checkout_revision VARCHAR(64) NOT NULL,
    address_id BIGINT NOT NULL,
    address_snapshot JSONB NOT NULL,
    customer_name VARCHAR(200) NOT NULL,
    customer_email VARCHAR(254) NOT NULL,
    status VARCHAR(24) NOT NULL CHECK (status IN ('PLACED','CONFIRMED','PREPARING','OUT_FOR_DELIVERY','DELIVERED','CANCELLED')),
    payment_method VARCHAR(8) NOT NULL DEFAULT 'COD' CHECK (payment_method = 'COD'),
    payment_status VARCHAR(12) NOT NULL DEFAULT 'PENDING' CHECK (payment_status IN ('PENDING','COLLECTED')),
    subtotal_paise BIGINT NOT NULL CHECK (subtotal_paise > 0),
    delivery_paise BIGINT NOT NULL DEFAULT 0 CHECK (delivery_paise >= 0),
    total_paise BIGINT NOT NULL CHECK (total_paise = subtotal_paise + delivery_paise),
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    UNIQUE (customer_id, request_key),
    CHECK ((status = 'DELIVERED') = (payment_status = 'COLLECTED'))
);
CREATE INDEX orders_customer_history ON public.orders(customer_id, created_at DESC, id DESC);
CREATE INDEX orders_status_date ON public.orders(status, created_at DESC, id DESC);

CREATE TABLE public.order_items (
    order_id BIGINT NOT NULL REFERENCES public.orders(id),
    product_id BIGINT NOT NULL REFERENCES public.products(id),
    sku VARCHAR(100) NOT NULL,
    name VARCHAR(200) NOT NULL,
    pack_weight_grams INTEGER NOT NULL CHECK (pack_weight_grams > 0),
    quantity INTEGER NOT NULL CHECK (quantity > 0),
    unit_price_paise BIGINT NOT NULL CHECK (unit_price_paise > 0),
    subtotal_paise BIGINT NOT NULL CHECK (subtotal_paise = quantity * unit_price_paise),
    PRIMARY KEY (order_id, product_id)
);

CREATE TABLE public.order_status_history (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    order_id BIGINT NOT NULL REFERENCES public.orders(id),
    actor_id BIGINT NOT NULL REFERENCES public.customer_accounts(id),
    previous_status VARCHAR(24),
    new_status VARCHAR(24) NOT NULL,
    reason VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    CHECK (new_status <> 'CANCELLED' OR nullif(btrim(reason), '') IS NOT NULL)
);
CREATE INDEX order_history_by_order ON public.order_status_history(order_id, id);
