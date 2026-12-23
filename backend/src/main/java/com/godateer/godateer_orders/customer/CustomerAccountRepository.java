package com.godateer.godateer_orders.customer;

import java.util.Optional;
import java.util.OptionalLong;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class CustomerAccountRepository {
    record Credentials(long id, String passwordHash, boolean verified, boolean enabled, long authVersion) {
        @Override
        public String toString() {
            return "Credentials[redacted]";
        }
    }

    private final JdbcTemplate jdbc;

    CustomerAccountRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    Optional<Credentials> findCredentials(String normalizedEmail) {
        return jdbc.query("""
                SELECT id, password_hash, email_verified_at IS NOT NULL, enabled, auth_version
                FROM public.customer_accounts WHERE normalized_email = ?
                """, statement -> statement.setString(1, normalizedEmail),
                result -> result.next()
                        ? Optional.of(new Credentials(result.getLong(1), result.getString(2), result.getBoolean(3),
                                result.getBoolean(4), result.getLong(5)))
                        : Optional.empty());
    }

    Optional<AuthenticatedAccount> findEnabledVerifiedAccount(long id) {
        return findEnabledVerifiedAccount(id, "");
    }

    Optional<AuthenticatedAccount> lockEnabledVerifiedAccount(long id) {
        return findEnabledVerifiedAccount(id, " FOR SHARE");
    }

    private Optional<AuthenticatedAccount> findEnabledVerifiedAccount(long id, String lockingClause) {
        return jdbc.query("""
                SELECT id, name, email, role, auth_version FROM public.customer_accounts
                WHERE id = ? AND enabled AND email_verified_at IS NOT NULL
                """ + lockingClause, statement -> statement.setLong(1, id),
                result -> result.next()
                        ? Optional.of(new AuthenticatedAccount(result.getLong(1), result.getString(2), result.getString(3),
                                AccountRole.valueOf(result.getString(4)), result.getLong(5)))
                        : Optional.empty());
    }

    boolean insertFirstSuperAdmin(String name, String email, String normalizedEmail, String passwordHash) {
        return jdbc.update("""
                INSERT INTO public.customer_accounts
                    (name, email, normalized_email, password_hash, role, email_verified_at)
                VALUES (?, ?, ?, ?, 'SUPER_ADMIN', statement_timestamp())
                ON CONFLICT DO NOTHING
                """, statement -> {
                    statement.setString(1, name);
                    statement.setString(2, email);
                    statement.setString(3, normalizedEmail);
                    statement.setString(4, passwordHash);
                }) == 1;
    }

    OptionalLong insertUnverifiedCustomer(String name, String email, String normalizedEmail, String passwordHash) {
        // Bind directly to the statement to avoid Spring's JDBC parameter trace logging.
        return jdbc.query("""
                INSERT INTO customer_accounts (name, email, normalized_email, password_hash, role)
                VALUES (?, ?, ?, ?, 'CUSTOMER')
                ON CONFLICT ON CONSTRAINT uq_customer_accounts_normalized_email DO NOTHING
                RETURNING id
                """, statement -> {
                    statement.setString(1, name);
                    statement.setString(2, email);
                    statement.setString(3, normalizedEmail);
                    statement.setString(4, passwordHash);
                }, result -> result.next() ? OptionalLong.of(result.getLong(1)) : OptionalLong.empty());
    }
}
