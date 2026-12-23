package com.godateer.godateer_orders.customer;

import java.security.Principal;

record AuthenticatedAccount(long id, String name, String email, AccountRole role, long authVersion)
        implements Principal {
    @Override
    public String getName() {
        return Long.toString(id);
    }

    @Override
    public String toString() {
        return "AuthenticatedAccount[id=" + id + ", role=" + role + "]";
    }
}
