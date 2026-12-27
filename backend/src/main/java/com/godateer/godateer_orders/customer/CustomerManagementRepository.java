package com.godateer.godateer_orders.customer;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import com.godateer.godateer_orders.observability.BusinessEvents;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class CustomerManagementRepository {
    private static final String FIELDS = "id, name, email, registered_at, email_verified_at, enabled";
    private static final String CUSTOMER = " FROM public.customer_accounts WHERE role = 'CUSTOMER'";
    private static final String ELIGIBLE = " AND enabled AND email_verified_at IS NOT NULL";
    private final JdbcClient jdbc;

    CustomerManagementRepository(JdbcClient jdbc) { this.jdbc = jdbc; }

    Page list(String query, String verification, String status, String order, int page, int size) {
        String filter = CUSTOMER + """
                 AND (:query = '' OR strpos(lower(name), lower(:query)) > 0 OR strpos(normalized_email, lower(:query)) > 0)
                 AND (:status = '' OR enabled = (:status = 'ENABLED'))
                 AND (:verification = '' OR (email_verified_at IS NOT NULL) = (:verification = 'VERIFIED'))
                """;
        var items = jdbc.sql("SELECT " + FIELDS + filter + " ORDER BY " + order + " NULLS LAST, id LIMIT :size OFFSET :offset")
                .params(java.util.Map.of("query", query, "verification", verification, "status", status,
                        "size", size, "offset", (long) page * size)).query(Summary.class).list();
        long total = jdbc.sql("SELECT count(*)" + filter)
                .params(java.util.Map.of("query", query, "verification", verification, "status", status))
                .query(Long.class).single();
        return new Page(items, page, size, total);
    }

    Optional<Summary> detail(long id) {
        return jdbc.sql("SELECT " + FIELDS + CUSTOMER + " AND id = :id").param("id", id).query(Summary.class).optional();
    }

    Optional<Profile> profile(long id) {
        return jdbc.sql("SELECT name, email, email_verified_at, contact_number" + CUSTOMER + ELIGIBLE + " AND id = :id")
                .param("id", id).query(Profile.class).optional();
    }

    Optional<Credentials> lockCurrent(AuthenticatedAccount actor) {
        return jdbc.sql("SELECT id, email, password_hash" + CUSTOMER + ELIGIBLE
                + " AND id = :id AND auth_version = :version FOR UPDATE")
                .param("id", actor.id()).param("version", actor.authVersion()).query(Credentials.class).optional();
    }

    Optional<Credentials> lockEligible(long id) {
        return jdbc.sql("SELECT id, email, password_hash" + CUSTOMER + ELIGIBLE + " AND id = :id FOR UPDATE")
                .param("id", id).query(Credentials.class).optional();
    }

    Optional<Credentials> lockRecipient(String normalized) {
        return jdbc.sql("SELECT id, email, password_hash" + CUSTOMER + ELIGIBLE + " AND normalized_email = :email FOR UPDATE")
                .param("email", normalized).query(Credentials.class).optional();
    }

    void updateProfile(long id, String name, String phone) {
        jdbc.sql("UPDATE public.customer_accounts SET name = :name, contact_number = :phone WHERE id = :id")
                .param("id", id).param("name", name).param("phone", phone, java.sql.Types.VARCHAR).update();
    }

    void setEnabled(long id, boolean enabled, long actor) {
        var target = jdbc.sql("SELECT " + FIELDS + CUSTOMER + " AND id = :id FOR UPDATE")
                .param("id", id).query(Summary.class).optional().orElseThrow(CustomerManagementService::notFound);
        if (target.emailVerifiedAt() == null) throw CustomerManagementService.conflict("Only verified customers can be enabled or disabled.");
        if (target.enabled() == enabled) return;
        jdbc.sql("UPDATE public.customer_accounts SET enabled = :enabled WHERE id = :id")
                .param("enabled", enabled).param("id", id).update();
        jdbc.sql("INSERT INTO public.customer_status_changes (customer_id, actor_id, enabled) VALUES (:id, :actor, :enabled)")
                .param("id", id).param("actor", actor).param("enabled", enabled).update();
        deleteReset(id);
        BusinessEvents.committed(enabled ? "customer_enabled" : "customer_disabled", "account", id);
    }

    void changePassword(long id, String hash) {
        jdbc.sql("""
                UPDATE public.customer_accounts SET password_hash = :hash, auth_version = auth_version + 1 WHERE id = :id
                """).param("hash", hash).param("id", id).update();
        jdbc.sql("""
                UPDATE public.customer_refresh_sessions SET revoked_at = clock_timestamp()
                WHERE account_id = :id AND revoked_at IS NULL
                """).param("id", id).update();
        deleteReset(id);
        BusinessEvents.committed("customer_password_changed", "account", id);
    }

    void deleteReset(long id) {
        jdbc.sql("DELETE FROM public.customer_password_resets WHERE customer_id = :id").param("id", id).update();
    }

    record Summary(long id, String name, String email, OffsetDateTime registeredAt, OffsetDateTime emailVerifiedAt, boolean enabled) {}
    record Profile(String name, String email, OffsetDateTime emailVerifiedAt, String contactNumber) {}
    record Page(List<Summary> items, int page, int size, long total) {}
    record Credentials(long id, String email, String passwordHash) {
        @Override public String toString() { return "Credentials[redacted]"; }
    }
}
