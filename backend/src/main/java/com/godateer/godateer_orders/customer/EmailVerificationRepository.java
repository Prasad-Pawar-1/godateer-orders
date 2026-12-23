package com.godateer.godateer_orders.customer;

import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class EmailVerificationRepository {
    record VerificationCandidate(long accountId, String passwordHash) {
        @Override
        public String toString() {
            return "VerificationCandidate[redacted]";
        }
    }

    record Recipient(long accountId, String email) {
        @Override
        public String toString() {
            return "Recipient[redacted]";
        }
    }

    private final JdbcTemplate jdbc;

    EmailVerificationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    void insert(long accountId, byte[] tokenHash) {
        jdbc.update("""
                INSERT INTO email_verification_tokens (account_id, token_hash, expires_at)
                VALUES (?, ?, clock_timestamp() + INTERVAL '30 minutes')
                """, statement -> {
                    statement.setLong(1, accountId);
                    statement.setBytes(2, tokenHash);
                });
    }

    Optional<Recipient> lockUnverifiedRecipient(String normalizedEmail) {
        return jdbc.query("""
                SELECT id, email FROM customer_accounts
                WHERE normalized_email = ? AND enabled AND role = 'CUSTOMER' AND email_verified_at IS NULL
                FOR UPDATE
                """, statement -> statement.setString(1, normalizedEmail),
                result -> result.next()
                        ? Optional.of(new Recipient(result.getLong(1), result.getString(2)))
                        : Optional.empty());
    }

    boolean hasRecentLink(long accountId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM email_verification_tokens
                    WHERE account_id = ? AND expires_at > clock_timestamp() + INTERVAL '25 minutes'
                )
                """, Boolean.class, accountId));
    }

    void deleteExpiredLinks(long accountId) {
        jdbc.update("""
                DELETE FROM email_verification_tokens
                WHERE account_id = ? AND expires_at <= clock_timestamp()
                """, accountId);
    }

    Optional<VerificationCandidate> findCandidate(byte[] tokenHash) {
        return jdbc.query("""
                SELECT account.id, account.password_hash
                FROM email_verification_tokens token
                JOIN customer_accounts account ON account.id = token.account_id
                WHERE token.token_hash = ?
                  AND token.expires_at > statement_timestamp()
                  AND account.enabled AND account.role = 'CUSTOMER' AND account.email_verified_at IS NULL
                """, statement -> statement.setBytes(1, tokenHash),
                result -> result.next()
                        ? Optional.of(new VerificationCandidate(result.getLong(1), result.getString(2)))
                        : Optional.empty());
    }

    boolean consumeAndVerify(long accountId, byte[] tokenHash) {
        // Resends and verification take the account lock before changing its tokens.
        boolean locked = jdbc.query("""
                SELECT id FROM customer_accounts
                WHERE id = ? AND enabled AND role = 'CUSTOMER' AND email_verified_at IS NULL
                FOR UPDATE
                """, statement -> statement.setLong(1, accountId), result -> {
                    return result.next();
                });
        if (!locked) {
            return false;
        }

        int verified = jdbc.update("""
                UPDATE customer_accounts account SET email_verified_at = clock_timestamp()
                WHERE account.id = ? AND EXISTS (
                    SELECT 1 FROM email_verification_tokens token
                    WHERE token.account_id = account.id AND token.token_hash = ?
                      AND token.expires_at > clock_timestamp()
                )
                """, statement -> {
                    statement.setLong(1, accountId);
                    statement.setBytes(2, tokenHash);
                });
        if (verified == 1) {
            jdbc.update("DELETE FROM email_verification_tokens WHERE account_id = ?", accountId);
        }
        return verified == 1;
    }
}
