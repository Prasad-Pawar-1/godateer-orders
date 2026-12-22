-- Local development fixture. All three prices are trial prices.
INSERT INTO public.products (sku, slug, name, description, pack_weight_grams, price_paise, active)
VALUES
    ('GOD-OYS-FRESH-200', 'oyster-mushrooms-200g', 'Fresh Oyster Mushrooms',
     'Sauté until golden or toss into a quick stir-fry.', 200, 5900, TRUE),
    ('GOD-OYS-DRIED-050', 'dried-oyster-mushrooms-50g', 'Dried Oyster Mushrooms',
     'Soak in warm water, then add to soups, curries or rice dishes.', 50, 13900, TRUE),
    ('GOD-OYS-POWDER-050', 'oyster-mushroom-powder-50g', 'Oyster Mushroom Powder',
     'Stir a spoonful into sauces, soups or marinades for a savoury boost.', 50, 14900, TRUE)
ON CONFLICT (slug) DO UPDATE SET
    sku = EXCLUDED.sku,
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    pack_weight_grams = EXCLUDED.pack_weight_grams,
    price_paise = EXCLUDED.price_paise,
    active = EXCLUDED.active;
