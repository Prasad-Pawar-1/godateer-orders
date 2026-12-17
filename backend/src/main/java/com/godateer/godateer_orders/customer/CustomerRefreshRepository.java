package com.godateer.godateer_orders.customer;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class CustomerRefreshRepository {
    record Family(UUID id, long accountId, Instant expiresAt, boolean revoked) {}

    private final JdbcTemplate jdbc;

    CustomerRefreshRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    void insertFamily(UUID id, long accountId, Instant expiresAt) {
        jdbc.update("""
                INSERT INTO public.customer_refresh_sessions (family_id, account_id, expires_at)
                VALUES (?, ?, ?)
                """, id, accountId, expiresAt.atOffset(ZoneOffset.UTC));
    }

    void insertToken(UUID familyId, byte[] hash) {
        jdbc.update("""
                INSERT INTO public.customer_refresh_tokens (family_id, token_hash) VALUES (?, ?)
                """, statement -> {
                    statement.setObject(1, familyId);
                    statement.setBytes(2, hash);
                });
    }

    Optional<Family> lockFamily(byte[] hash) {
        return jdbc.query("""
                SELECT family.family_id, family.account_id, family.expires_at, family.revoked_at IS NOT NULL
                FROM public.customer_refresh_sessions family
                JOIN public.customer_refresh_tokens token USING (family_id)
                WHERE token.token_hash = ?
                FOR UPDATE OF family
                """, statement -> statement.setBytes(1, hash),
                result -> result.next()
                        ? Optional.of(new Family(result.getObject(1, UUID.class), result.getLong(2),
                                result.getObject(3, OffsetDateTime.class).toInstant(), result.getBoolean(4)))
                        : Optional.empty());
    }

    boolean isRotated(byte[] hash) {
        // This statement sees rotation committed by the previous holder of the family lock.
        return Boolean.TRUE.equals(jdbc.query("""
                SELECT rotated_at IS NOT NULL FROM public.customer_refresh_tokens WHERE token_hash = ?
                """, statement -> statement.setBytes(1, hash),
                result -> result.next() && result.getBoolean(1)));
    }

    void markRotated(byte[] hash) {
        jdbc.update("""
                UPDATE public.customer_refresh_tokens SET rotated_at = clock_timestamp()
                WHERE token_hash = ? AND rotated_at IS NULL
                """, statement -> statement.setBytes(1, hash));
    }

    void revoke(UUID familyId) {
        jdbc.update("""
                UPDATE public.customer_refresh_sessions SET revoked_at = clock_timestamp()
                WHERE family_id = ? AND revoked_at IS NULL
                """, familyId);
    }
}
