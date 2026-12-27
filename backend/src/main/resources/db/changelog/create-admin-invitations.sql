CREATE TABLE public.admin_invitations (
    account_id BIGINT PRIMARY KEY REFERENCES public.customer_accounts (id) ON DELETE CASCADE,
    token_hash BYTEA NOT NULL UNIQUE CHECK (octet_length(token_hash) = 32),
    issued_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL CHECK (expires_at > issued_at)
);
