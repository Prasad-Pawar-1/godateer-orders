package com.godateer.godateer_orders.customer;

import com.godateer.godateer_orders.observability.RequestContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.task.TaskExecutor;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Component
class OrderNotifications {
    private static final Logger LOG = LoggerFactory.getLogger(OrderNotifications.class);
    private final ObjectProvider<JavaMailSender> sender;
    private final TaskExecutor executor;
    private final String from;

    OrderNotifications(ObjectProvider<JavaMailSender> sender, @Qualifier("applicationTaskExecutor") TaskExecutor executor,
            @Value("${app.auth.mail-from:}") String from) {
        this.sender = sender;
        this.executor = executor;
        this.from = from;
    }

    void afterCommit(long id, String number, String status, String email) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() {
                try {
                    executor.execute(RequestContext.carry(() -> send(id, number, status, email)));
                } catch (RuntimeException failure) {
                    LOG.warn("order_notification_scheduling_failed order_id={}", id);
                }
            }
        });
    }

    private void send(long id, String number, String status, String email) {
        try {
            var mail = sender.getIfAvailable();
            if (mail == null || from.isBlank()) {
                LOG.warn("order_notification_unconfigured order_id={}", id);
                return;
            }
            var message = new SimpleMailMessage();
            message.setFrom(from);
            message.setTo(email);
            message.setSubject("Godateer Orders · " + number);
            String details = switch (status) {
                case "PLACED" -> "We received your order. It awaits staff confirmation. Payment is cash on delivery.";
                case "DELIVERED" -> "Your order was delivered and cash collection was recorded.";
                case "CANCELLED" -> "Your order was cancelled.";
                default -> throw new IllegalArgumentException("Unsupported order notification");
            };
            message.setText("Order " + number + "\n\n" + details);
            mail.send(message);
            LOG.info("order_notification_delivered order_id={} status={}", id, status);
        } catch (RuntimeException failure) {
            LOG.warn("order_notification_failed order_id={} exception_type={}", id, failure.getClass().getSimpleName());
        }
    }
}
