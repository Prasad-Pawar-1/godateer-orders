package com.godateer.godateer_orders.customer;

import java.net.URI;

public interface AdminInvitationSender {
    void send(String recipient, URI link);
}
