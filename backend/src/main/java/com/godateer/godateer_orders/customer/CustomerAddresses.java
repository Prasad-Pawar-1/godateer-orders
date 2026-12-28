package com.godateer.godateer_orders.customer;

import java.sql.Types;
import java.util.List;
import com.godateer.godateer_orders.observability.BusinessEvents;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.godateer.godateer_orders.customer.CustomerManagementService.*;

@Service
class CustomerAddresses {
    private static final String FIELDS = """
            id, label, recipient_name, contact_number, line1, line2, landmark, locality, district, state, pin_code, is_default
            """;
    private final JdbcClient jdbc;
    private final CustomerManagementRepository accounts;

    CustomerAddresses(JdbcClient jdbc, CustomerManagementRepository accounts) {
        this.jdbc = jdbc;
        this.accounts = accounts;
    }

    List<Address> list(long owner) {
        return jdbc.sql("SELECT " + FIELDS + " FROM public.customer_addresses WHERE customer_id = :owner ORDER BY is_default DESC, id")
                .param("owner", owner).query(Address.class).list();
    }

    @Transactional
    public Address create(AuthenticatedAccount actor, Input input) {
        lock(actor);
        Address address = fields(jdbc.sql("""
                INSERT INTO public.customer_addresses
                    (customer_id, label, recipient_name, contact_number, line1, line2, landmark, locality, district, state, pin_code, is_default)
                VALUES (:owner, :label, :recipient, :phone, :line1, :line2, :landmark, :locality, :district, :state, :pin,
                    NOT EXISTS (SELECT 1 FROM public.customer_addresses WHERE customer_id = :owner))
                RETURNING
                """ + FIELDS).param("owner", actor.id()), input).query(Address.class).single();
        BusinessEvents.committed("address_created", "address", address.id());
        return address;
    }

    @Transactional
    public Address update(AuthenticatedAccount actor, long id, Input input) {
        lock(actor);
        return fields(jdbc.sql("""
                UPDATE public.customer_addresses SET label = :label, recipient_name = :recipient, contact_number = :phone,
                    line1 = :line1, line2 = :line2, landmark = :landmark, locality = :locality, district = :district,
                    state = :state, pin_code = :pin
                WHERE customer_id = :owner AND id = :id RETURNING
                """ + FIELDS).param("owner", actor.id()).param("id", id), input).query(Address.class).optional()
                .orElseThrow(CustomerManagementService::notFound);
    }

    @Transactional
    public void remove(AuthenticatedAccount actor, long id) {
        lock(actor);
        boolean wasDefault = jdbc.sql("""
                DELETE FROM public.customer_addresses WHERE customer_id = :owner AND id = :id RETURNING is_default
                """).param("owner", actor.id()).param("id", id).query(Boolean.class).optional()
                .orElseThrow(CustomerManagementService::notFound);
        if (wasDefault) jdbc.sql("""
                UPDATE public.customer_addresses SET is_default = TRUE WHERE customer_id = :owner AND id =
                    (SELECT min(id) FROM public.customer_addresses WHERE customer_id = :owner)
                """).param("owner", actor.id()).update();
        BusinessEvents.committed("address_removed", "address", id);
    }

    @Transactional
    public void makeDefault(AuthenticatedAccount actor, long id) {
        lock(actor);
        boolean exists = jdbc.sql("SELECT EXISTS (SELECT 1 FROM public.customer_addresses WHERE customer_id = :owner AND id = :id)")
                .param("owner", actor.id()).param("id", id).query(Boolean.class).single();
        if (!exists) throw notFound();
        jdbc.sql("UPDATE public.customer_addresses SET is_default = FALSE WHERE customer_id = :owner AND is_default AND id <> :id")
                .param("owner", actor.id()).param("id", id).update();
        int changed = jdbc.sql("""
                UPDATE public.customer_addresses SET is_default = TRUE WHERE customer_id = :owner AND id = :id AND NOT is_default
                """)
                .param("owner", actor.id()).param("id", id).update();
        if (changed != 0) BusinessEvents.committed("address_default_selected", "address", id);
    }

    private void lock(AuthenticatedAccount actor) {
        accounts.lockCurrent(actor).orElseThrow(CustomerManagementService::unauthorized);
    }

    private JdbcClient.StatementSpec fields(JdbcClient.StatementSpec statement, Input input) {
        if (input.pinCode() == null || !input.pinCode().strip().matches("[1-9][0-9]{5}")) throw bad("Enter a valid six-digit PIN code.");
        return statement.param("label", required(input.label(), 40, "Label"))
                .param("recipient", required(input.recipientName(), 200, "Recipient name"))
                .param("phone", contact(input.contactNumber())).param("line1", required(input.line1(), 200, "Address line 1"))
                .param("line2", optional(input.line2(), 200, "Address line 2"), Types.VARCHAR)
                .param("landmark", optional(input.landmark(), 120, "Landmark"), Types.VARCHAR)
                .param("locality", required(input.locality(), 100, "Village or city"))
                .param("district", required(input.district(), 100, "District"))
                .param("state", required(input.state(), 100, "State")).param("pin", input.pinCode().strip());
    }

    record Input(String label, String recipientName, String contactNumber, String line1, String line2,
            String landmark, String locality, String district, String state, String pinCode) {}
    record Address(long id, String label, String recipientName, String contactNumber, String line1, String line2,
            String landmark, String locality, String district, String state, String pinCode, boolean isDefault) {}
}
