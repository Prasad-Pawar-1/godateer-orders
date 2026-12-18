CREATE TABLE public.customer_refresh_sessions (
    family_id UUID PRIMARY KEY,
    account_id BIGINT NOT NULL REFERENCES public.customer_accounts (id) ON DELETE CASCADE,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    revoked_at TIMESTAMP WITH TIME ZONE
);

CREATE INDEX customer_refresh_sessions_account_id_idx
    ON public.customer_refresh_sessions (account_id);

CREATE TABLE public.customer_refresh_tokens (
    token_hash BYTEA PRIMARY KEY CHECK (octet_length(token_hash) = 32),
    family_id UUID NOT NULL REFERENCES public.customer_refresh_sessions (family_id) ON DELETE CASCADE,
    rotated_at TIMESTAMP WITH TIME ZONE
);

CREATE INDEX customer_refresh_tokens_family_id_idx
    ON public.customer_refresh_tokens (family_id);

CREATE UNIQUE INDEX customer_refresh_tokens_active_family_idx
    ON public.customer_refresh_tokens (family_id) WHERE rotated_at IS NULL;
