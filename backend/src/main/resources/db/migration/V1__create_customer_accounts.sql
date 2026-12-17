CREATE TABLE customer_accounts (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name VARCHAR(200) NOT NULL,
    email VARCHAR(254) NOT NULL,
    normalized_email VARCHAR(254) COLLATE "C" NOT NULL,
    password_hash TEXT NOT NULL,
    role VARCHAR(32) NOT NULL,
    email_verified_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_customer_accounts_normalized_email UNIQUE (normalized_email)
);
