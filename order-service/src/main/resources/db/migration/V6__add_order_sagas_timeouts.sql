-- =====================================================================
-- V6 (Módulo 4, bloque 7c): el SERENO apunta en la página cuántas veces la ha encontrado parada
-- EN EL PASO ACTUAL (al cambiar de paso vuelve a 0). Con eso decide:
--   - Cobrando:     pregunta otra vez a Pagos hasta 3 veces; a la 4ª se rinde y devuelve el stock.
--   - Devolviendo:  reenvía "devuelve" siempre; a partir de la 3ª visita, además, da la ALARMA.
-- DEFAULT 0: las sagas que ya existían empiezan sin visitas (Flyway la añade sin romper nada).
-- =====================================================================
ALTER TABLE order_sagas ADD COLUMN timeouts INTEGER NOT NULL DEFAULT 0;
ALTER TABLE order_sagas ADD CONSTRAINT ck_order_sagas_timeouts CHECK (timeouts >= 0);
