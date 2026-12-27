ALTER TABLE public.customer_accounts ADD COLUMN contact_number VARCHAR(10)
    CHECK (contact_number ~ '^[6-9][0-9]{9}$');
ALTER TABLE public.customer_accounts ADD COLUMN registered_at TIMESTAMPTZ;
ALTER TABLE public.customer_accounts ALTER COLUMN registered_at SET DEFAULT clock_timestamp();

CREATE TABLE public.customer_status_changes (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    customer_id BIGINT NOT NULL REFERENCES public.customer_accounts(id),
    actor_id BIGINT NOT NULL REFERENCES public.customer_accounts(id),
    enabled BOOLEAN NOT NULL,
    changed_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);

CREATE TABLE public.customer_addresses (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    customer_id BIGINT NOT NULL REFERENCES public.customer_accounts(id),
    label VARCHAR(40) NOT NULL CHECK (btrim(label) <> ''),
    recipient_name VARCHAR(200) NOT NULL CHECK (btrim(recipient_name) <> ''),
    contact_number VARCHAR(10) NOT NULL CHECK (contact_number ~ '^[6-9][0-9]{9}$'),
    line1 VARCHAR(200) NOT NULL CHECK (btrim(line1) <> ''),
    line2 VARCHAR(200),
    landmark VARCHAR(120),
    locality VARCHAR(100) NOT NULL CHECK (btrim(locality) <> ''),
    district VARCHAR(100) NOT NULL CHECK (btrim(district) <> ''),
    state VARCHAR(100) NOT NULL CHECK (btrim(state) <> ''),
    pin_code VARCHAR(6) NOT NULL CHECK (pin_code ~ '^[1-9][0-9]{5}$'),
    is_default BOOLEAN NOT NULL DEFAULT FALSE
);
CREATE INDEX customer_addresses_owner ON public.customer_addresses(customer_id, id);
CREATE UNIQUE INDEX customer_one_default_address ON public.customer_addresses(customer_id) WHERE is_default;

CREATE TABLE public.customer_password_resets (
    customer_id BIGINT PRIMARY KEY REFERENCES public.customer_accounts(id),
    token_hash BYTEA NOT NULL UNIQUE CHECK (octet_length(token_hash) = 32),
    issued_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL CHECK (expires_at > issued_at)
);
