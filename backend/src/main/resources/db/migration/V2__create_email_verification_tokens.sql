CREATE TABLE email_verification_tokens (
    account_id BIGINT PRIMARY KEY REFERENCES customer_accounts (id) ON DELETE CASCADE,
    token_hash BYTEA NOT NULL UNIQUE CHECK (octet_length(token_hash) = 32),
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL
);
