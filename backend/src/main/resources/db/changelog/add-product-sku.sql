ALTER TABLE public.products ADD COLUMN sku VARCHAR(160);

UPDATE public.products
SET sku = CASE slug
    WHEN 'oyster-mushrooms-200g' THEN 'GOD-OYS-FRESH-200'
    WHEN 'dried-oyster-mushrooms-50g' THEN 'GOD-OYS-DRIED-050'
    WHEN 'oyster-mushroom-powder-50g' THEN 'GOD-OYS-POWDER-050'
    ELSE 'legacy-' || slug
END;

ALTER TABLE public.products
    ALTER COLUMN sku SET NOT NULL,
    ADD CONSTRAINT uq_products_sku UNIQUE (sku),
    ADD CONSTRAINT ck_products_sku_not_blank CHECK (btrim(sku) <> '');
