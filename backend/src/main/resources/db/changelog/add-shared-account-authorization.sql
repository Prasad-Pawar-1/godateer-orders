ALTER TABLE public.customer_accounts
    ADD COLUMN enabled BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN auth_version BIGINT NOT NULL DEFAULT 0 CHECK (auth_version >= 0),
    ADD CONSTRAINT ck_customer_accounts_role CHECK (role IN ('CUSTOMER', 'ADMIN', 'SUPER_ADMIN'));

CREATE UNIQUE INDEX uq_customer_accounts_super_admin
    ON public.customer_accounts (role) WHERE role = 'SUPER_ADMIN';
