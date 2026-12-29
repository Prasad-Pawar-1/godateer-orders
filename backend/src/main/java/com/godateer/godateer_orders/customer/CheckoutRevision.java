package com.godateer.godateer_orders.customer;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import tools.jackson.databind.json.JsonMapper;

final class CheckoutRevision {
    private static final JsonMapper JSON = new JsonMapper();
    private CheckoutRevision() {}

    static String of(CustomerCartService.Checkout checkout) {
        var address = checkout.addresses().stream()
                .filter(item -> Long.valueOf(item.id()).equals(checkout.selectedAddressId())).findFirst().orElseThrow();
        var items = checkout.cart().items().stream()
                .map(item -> List.of(item.productId(), item.quantity(), item.pricePaise())).toList();
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(
                    JSON.writeValueAsString(List.of(items, address)).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
