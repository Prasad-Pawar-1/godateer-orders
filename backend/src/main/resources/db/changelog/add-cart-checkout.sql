CREATE TABLE public.customer_cart_items (
    customer_id BIGINT NOT NULL REFERENCES public.customer_accounts(id),
    product_id BIGINT NOT NULL REFERENCES public.products(id),
    quantity INTEGER NOT NULL CHECK (quantity BETWEEN 1 AND 10000),
    accepted_price_paise NUMERIC(10,0) NOT NULL CHECK (accepted_price_paise > 0),
    PRIMARY KEY (customer_id, product_id)
);
CREATE INDEX cart_product_reference ON public.customer_cart_items(product_id);

CREATE TABLE public.serviceable_pins (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    pin_code VARCHAR(6) NOT NULL UNIQUE CHECK (pin_code ~ '^[1-9][0-9]{5}$'),
    enabled BOOLEAN NOT NULL DEFAULT TRUE
);
