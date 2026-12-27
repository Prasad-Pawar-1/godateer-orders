package com.godateer.godateer_orders.observability;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

public final class BusinessEvents {
    private static final Logger LOG = LoggerFactory.getLogger(BusinessEvents.class);

    private BusinessEvents() {}

    /** The action must be a code constant. Pass internal identifiers, never user-provided values. */
    public static void committed(String action, String entity, long id) {
        committed(() -> LOG.info("business_event action={} {}_id={}", action, entity, id));
    }

    public static void inventoryAdjusted(long productId, long movementId) {
        committed(() -> LOG.info("business_event action=inventory_adjusted product_id={} movement_id={}", productId, movementId));
    }

    public static void security(String action) {
        LOG.info("security_event action={}", action);
    }

    private static void committed(Runnable write) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            write.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() { write.run(); }
        });
    }
}
