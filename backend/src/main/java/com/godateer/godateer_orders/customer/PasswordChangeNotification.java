package com.godateer.godateer_orders.customer;

import java.time.Instant;

import com.godateer.godateer_orders.observability.RequestContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Component
class PasswordChangeNotification {
    private static final Logger LOG = LoggerFactory.getLogger(PasswordChangeNotification.class);
    private final ObjectProvider<PasswordChangeSender> sender;
    private final TaskExecutor executor;

    PasswordChangeNotification(ObjectProvider<PasswordChangeSender> sender,
            @Qualifier("applicationTaskExecutor") TaskExecutor executor) {
        this.sender = sender;
        this.executor = executor;
    }

    void afterCommit(long accountId, String email) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                Instant changedAt = Instant.now();
                try {
                    executor.execute(RequestContext.carry(() -> deliver(accountId, email, changedAt)));
                } catch (RuntimeException failure) {
                    LOG.warn("password_change_notification_scheduling_failed account_id={} exception_type={}",
                            accountId, failure.getClass().getSimpleName());
                }
            }
        });
    }

    private void deliver(long accountId, String email, Instant changedAt) {
        try {
            var delivery = sender.getIfAvailable();
            if (delivery == null) {
                LOG.warn("password_change_notification_unconfigured account_id={}", accountId);
                return;
            }
            delivery.send(email, changedAt);
            LOG.info("password_change_notification_delivered account_id={}", accountId);
        } catch (RuntimeException failure) {
            LOG.warn("password_change_notification_failed account_id={} exception_type={}",
                    accountId, failure.getClass().getSimpleName());
        }
    }
}
