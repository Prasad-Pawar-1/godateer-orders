package com.godateer.godateer_orders.catalogue;

public record ProductResponse(long id, String sku, String slug, String name, String description,
        int packWeightGrams, int pricePaise, boolean inStock, Integer lowStockPackets) {}
