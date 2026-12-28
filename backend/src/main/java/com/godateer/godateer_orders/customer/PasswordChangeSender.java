package com.godateer.godateer_orders.customer;

import java.time.Instant;

public interface PasswordChangeSender {
    void send(String recipient, Instant changedAt);
}
