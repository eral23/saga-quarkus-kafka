-- =====================================================================
-- Datos de DEMOSTRACIÓN: un estante con algunos productos, para probar en dev mode.
-- - Vive en db/demo (NO en db/migration): solo se aplica donde lo pide quarkus.flyway.locations (hoy: %dev).
--   En prod el stock lo carga el negocio (el almacén), no una migración.
-- - "R__" = migración REPETIBLE: Flyway la vuelve a aplicar cuando cambia su contenido.
-- - ON CONFLICT DO NOTHING: si el producto ya existe, no lo toca (no "rellena" el estante en cada arranque).
-- =====================================================================
INSERT INTO stock_items (product_id, available) VALUES
    ('SKU-1001', 100),
    ('SKU-2002', 50),
    ('SKU-3003', 3),     -- pocas unidades: pide 4 y verás un StockRejected OUT_OF_STOCK
    ('SKU-SOLDOUT', 0)   -- agotado
ON CONFLICT (product_id) DO NOTHING;
