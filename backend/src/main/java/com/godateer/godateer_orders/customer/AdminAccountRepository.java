package com.godateer.godateer_orders.customer;

import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class AdminAccountRepository {
    enum Status { PENDING, ENABLED, DISABLED }

    enum Sort {
        NAME("lower(name)"), EMAIL("normalized_email"), STATUS("status");

        private final String column;

        Sort(String column) {
            this.column = column;
        }
    }

    record Account(long id, String name, String email, Status status) {}
    record Page(List<Account> items, int page, int size, long total) {}
    record LockedAccount(String email, boolean verified) {}

    private static final String STATUS = """
            CASE WHEN email_verified_at IS NULL THEN 'PENDING' WHEN enabled THEN 'ENABLED' ELSE 'DISABLED' END
            """;
    private static final String FILTER = """
            FROM public.customer_accounts WHERE role = 'ADMIN'
              AND (strpos(lower(name), lower(:query)) > 0 OR strpos(normalized_email, lower(:query)) > 0)
              AND (:status = '' OR (
            """ + STATUS + ") = :status)";

    private final JdbcClient jdbc;
    private final JdbcTemplate statements;

    AdminAccountRepository(JdbcClient jdbc, JdbcTemplate statements) {
        this.jdbc = jdbc;
        this.statements = statements;
    }

    Page list(String query, String status, Sort sort, boolean descending, int page, int size) {
        long total = jdbc.sql("SELECT count(*) " + FILTER).param("query", query).param("status", status)
                .query(Long.class).single();
        var items = jdbc.sql("SELECT id, name, email, " + STATUS + " AS status " + FILTER
                        + " ORDER BY " + sort.column + (descending ? " DESC" : " ASC")
                        + ", id LIMIT :size OFFSET :offset")
                .param("query", query).param("status", status).param("size", size)
                .param("offset", (long) page * size)
                .query((row, index) -> new Account(row.getLong("id"), row.getString("name"),
                        row.getString("email"), Status.valueOf(row.getString("status")))).list();
        return new Page(items, page, size, total);
    }

    Optional<Long> reserve(String name, String email, String normalized, String placeholderHash) {
        return statements.query("""
                INSERT INTO public.customer_accounts (name, email, normalized_email, password_hash, role, enabled)
                VALUES (?, ?, ?, ?, 'ADMIN', FALSE)
                ON CONFLICT (normalized_email) DO NOTHING RETURNING id
                """, statement -> {
                    statement.setString(1, name);
                    statement.setString(2, email);
                    statement.setString(3, normalized);
                    statement.setString(4, placeholderHash);
                }, result -> result.next() ? Optional.of(result.getLong(1)) : Optional.empty());
    }

    Optional<LockedAccount> lock(long id) {
        return jdbc.sql("""
                SELECT email, email_verified_at IS NOT NULL AS verified
                FROM public.customer_accounts WHERE id = :id AND role = 'ADMIN' FOR UPDATE
                """).param("id", id).query((row, index) ->
                        new LockedAccount(row.getString("email"), row.getBoolean("verified"))).optional();
    }

    boolean issue(long id, byte[] hash) {
        return statements.update("""
                INSERT INTO public.admin_invitations (account_id, token_hash, issued_at, expires_at)
                VALUES (?, ?, statement_timestamp(), statement_timestamp() + INTERVAL '24 hours')
                ON CONFLICT (account_id) DO UPDATE
                SET token_hash = EXCLUDED.token_hash, issued_at = EXCLUDED.issued_at, expires_at = EXCLUDED.expires_at
                WHERE admin_invitations.issued_at <= EXCLUDED.issued_at - INTERVAL '5 minutes'
                """, statement -> {
                    statement.setLong(1, id);
                    statement.setBytes(2, hash);
                }) == 1;
    }

    Optional<Long> findValid(byte[] hash) {
        return statements.query("""
                SELECT account_id FROM public.admin_invitations
                WHERE token_hash = ? AND expires_at > clock_timestamp()
                """, statement -> statement.setBytes(1, hash),
                result -> result.next() ? Optional.of(result.getLong(1)) : Optional.empty());
    }

    boolean consume(long id, byte[] hash) {
        return statements.update("""
                DELETE FROM public.admin_invitations
                WHERE account_id = ? AND token_hash = ? AND expires_at > clock_timestamp()
                """, statement -> {
                    statement.setLong(1, id);
                    statement.setBytes(2, hash);
                }) == 1;
    }

    void activate(long id, String hash) {
        statements.update("""
                UPDATE public.customer_accounts
                SET password_hash = ?, enabled = TRUE, email_verified_at = clock_timestamp()
                WHERE id = ? AND role = 'ADMIN' AND email_verified_at IS NULL
                """, statement -> {
                    statement.setString(1, hash);
                    statement.setLong(2, id);
                });
    }

    boolean setEnabled(long id, boolean enabled) {
        return jdbc.sql("""
                UPDATE public.customer_accounts SET enabled = :enabled
                WHERE id = :id AND role = 'ADMIN' AND email_verified_at IS NOT NULL
                  AND enabled IS DISTINCT FROM :enabled
                """).param("enabled", enabled).param("id", id).update() == 1;
    }
}
