package com.godateer.godateer_orders.customer;

import java.math.BigDecimal;
import java.util.LinkedHashSet;
import java.util.stream.Collectors;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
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
    private final String[] staffRecipients;

    OrderNotifications(ObjectProvider<JavaMailSender> sender, @Qualifier("applicationTaskExecutor") TaskExecutor executor,
            @Value("${app.auth.mail-from:}") String from,
            @Value("${app.orders.staff-recipients:}") String staffRecipients) {
        this.sender = sender;
        this.executor = executor;
        this.from = from;
        this.staffRecipients = parseStaffRecipients(staffRecipients);
        if (this.staffRecipients.length == 0) {
            LOG.warn("staff_order_notification_recipients_missing property=app.orders.staff-recipients");
        } else {
            LOG.info("staff_order_notification_recipients_configured recipient_count={}", this.staffRecipients.length);
        }
    }

    private static String[] parseStaffRecipients(String configured) {
        var recipients = new LinkedHashSet<String>();
        int invalid = 0;
        for (String entry : configured.split("[,;]")) {
            if (entry.isBlank()) continue;
            try {
                var address = new InternetAddress(entry.strip(), true);
                address.validate();
                if (address.isGroup()) throw new AddressException("Group addresses are not supported.");
                recipients.add(address.getAddress());
            } catch (AddressException ignored) {
                invalid++;
            }
        }
        if (invalid > 0) LOG.warn("staff_order_notification_invalid_recipients invalid_count={}", invalid);
        return recipients.toArray(String[]::new);
    }

    void afterCommit(long id, String number, String status, String email) {
        String details = switch (status) {
            case "PLACED" -> "We received your order. It awaits staff confirmation. Payment is cash on delivery.";
            case "DELIVERED" -> "Your order was delivered and cash collection was recorded.";
            case "CANCELLED" -> "Your order was cancelled.";
            case "DELIVERY_FAILED" -> "We could not complete delivery. Cash collection was not recorded. Check My Orders for the latest status.";
            default -> throw new IllegalArgumentException("Unsupported order notification");
        };
        var message = message(number, "Order " + number + "\n\n" + details);
        message.setTo(email);
        schedule(id, status, "customer", message);
    }

    void staffAfterCommit(long id, OrderService.Detail order) {
        if (staffRecipients.length == 0) return;
        String number = order.summary().orderNumber();
        String packets = order.items().stream().map(item -> item.sku() + ": " + item.quantity() + " packet(s)")
                .collect(Collectors.joining("\n"));
        String total = BigDecimal.valueOf(order.summary().totalPaise(), 2).toPlainString();
        String text = "New COD order " + number + "\n\n" + packets
                + "\n\nTotal: INR " + total + "\nOpen Staff workspace → Orders and review " + number + ".";
        var messages = new SimpleMailMessage[staffRecipients.length];
        for (int i = 0; i < staffRecipients.length; i++) {
            var message = message(number, text);
            message.setSubject("New COD order · " + number);
            message.setTo(staffRecipients[i]);
            messages[i] = message;
        }
        schedule(id, "PLACED", "staff", messages);
    }

    private SimpleMailMessage message(String number, String text) {
        var message = new SimpleMailMessage();
        message.setFrom(from);
        message.setSubject("Godateer Orders · " + number);
        message.setText(text);
        return message;
    }

    private void schedule(long id, String status, String audience, SimpleMailMessage... messages) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() {
                try {
                    if ("staff".equals(audience)) {
                        LOG.info("staff_order_notification_scheduling order_id={} recipient_count={}", id, staffRecipients.length);
                    }
                    executor.execute(RequestContext.carry(() -> send(id, status, audience, messages)));
                } catch (RuntimeException failure) {
                    LOG.warn("order_notification_scheduling_failed order_id={} audience={}", id, audience);
                }
            }
        });
    }

    private void send(long id, String status, String audience, SimpleMailMessage... messages) {
        try {
            var mail = sender.getIfAvailable();
            if (mail == null || from.isBlank()) {
                LOG.warn("order_notification_unconfigured order_id={} audience={}", id, audience);
                return;
            }
            mail.send(messages);
            LOG.info("order_notification_delivered order_id={} status={} audience={}", id, status, audience);
        } catch (RuntimeException failure) {
            LOG.warn("order_notification_failed order_id={} audience={} exception_type={}", id, audience, failure.getClass().getSimpleName());
        }
    }
}
