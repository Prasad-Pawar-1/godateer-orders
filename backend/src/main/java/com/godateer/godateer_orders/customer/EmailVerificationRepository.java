package com.godateer.godateer_orders.customer;

import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class EmailVerificationRepository {
    private final JdbcTemplate jdbc;

    EmailVerificationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    void insert(long accountId, byte[] tokenHash) {
        jdbc.update("""
                INSERT INTO email_verification_tokens (account_id, token_hash, expires_at)
                VALUES (?, ?, statement_timestamp() + INTERVAL '30 minutes')
                """, statement -> {
                    statement.setLong(1, accountId);
                    statement.setBytes(2, tokenHash);
                });
    }

    Optional<String> findPasswordHash(byte[] tokenHash) {
        return jdbc.query("""
                SELECT account.password_hash
                FROM email_verification_tokens token
                JOIN customer_accounts account ON account.id = token.account_id
                WHERE token.token_hash = ?
                  AND token.expires_at > statement_timestamp()
                  AND account.email_verified_at IS NULL
                """, statement -> statement.setBytes(1, tokenHash),
                result -> result.next() ? Optional.of(result.getString(1)) : Optional.empty());
    }

    boolean consumeAndVerify(byte[] tokenHash) {
        return jdbc.update("""
                WITH consumed AS (
                    DELETE FROM email_verification_tokens
                    WHERE token_hash = ? AND expires_at > clock_timestamp()
                    RETURNING account_id
                )
                UPDATE customer_accounts account
                SET email_verified_at = clock_timestamp()
                FROM consumed
                WHERE account.id = consumed.account_id AND account.email_verified_at IS NULL
                """, statement -> statement.setBytes(1, tokenHash)) == 1;
    }
}
