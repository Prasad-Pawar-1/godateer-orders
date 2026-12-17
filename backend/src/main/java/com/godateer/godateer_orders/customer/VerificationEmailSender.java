package com.godateer.godateer_orders.customer;

import java.net.URI;

public interface VerificationEmailSender {
    void send(String recipient, URI confirmationLink);
}
