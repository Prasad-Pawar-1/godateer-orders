package com.godateer.godateer_orders.customer;

import java.util.Optional;
import java.util.OptionalLong;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class CustomerAccountRepository {
    record Credentials(long id, String passwordHash, boolean verified) {
        @Override
        public String toString() {
            return "Credentials[redacted]";
        }
    }

    record CustomerProfile(long id, String name, String email) {}

    private final JdbcTemplate jdbc;

    CustomerAccountRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    Optional<Credentials> findCustomerCredentials(String normalizedEmail) {
        return jdbc.query("""
                SELECT id, password_hash, email_verified_at IS NOT NULL
                FROM customer_accounts WHERE normalized_email = ? AND role = 'CUSTOMER'
                """, statement -> statement.setString(1, normalizedEmail),
                result -> result.next()
                        ? Optional.of(new Credentials(result.getLong(1), result.getString(2), result.getBoolean(3)))
                        : Optional.empty());
    }

    Optional<CustomerProfile> findVerifiedCustomer(long id) {
        return jdbc.query("""
                SELECT id, name, email FROM customer_accounts
                WHERE id = ? AND role = 'CUSTOMER' AND email_verified_at IS NOT NULL
                """, statement -> statement.setLong(1, id),
                result -> result.next()
                        ? Optional.of(new CustomerProfile(result.getLong(1), result.getString(2), result.getString(3)))
                        : Optional.empty());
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
