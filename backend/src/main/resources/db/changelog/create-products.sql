CREATE TABLE public.products (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    slug VARCHAR(150) NOT NULL UNIQUE,
    name VARCHAR(200) NOT NULL,
    description TEXT NOT NULL,
    pack_weight_grams INTEGER NOT NULL CHECK (pack_weight_grams > 0),
    price_paise INTEGER NOT NULL CHECK (price_paise >= 0),
    active BOOLEAN NOT NULL DEFAULT FALSE
);
