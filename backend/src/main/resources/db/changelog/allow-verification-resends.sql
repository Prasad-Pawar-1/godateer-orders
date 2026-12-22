ALTER TABLE public.email_verification_tokens
    DROP CONSTRAINT email_verification_tokens_pkey,
    DROP CONSTRAINT email_verification_tokens_token_hash_key,
    ADD PRIMARY KEY (token_hash);
CREATE INDEX email_verification_tokens_account_expiry_idx
    ON public.email_verification_tokens (account_id, expires_at);
