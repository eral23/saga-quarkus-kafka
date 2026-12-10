-- =====================================================================
-- V5 (Módulo 4, bloque 7d): el REEMBOLSO. Un cobro COMPLETED puede DEVOLVERSE: pasa a REFUNDED.
-- (La compensación de un cobro que llegó TARDE, cuando el pedido ya se estaba rechazando.)
-- No tocamos V1-V4 (ya están aplicados): un cambio siempre va en una versión NUEVA.
-- =====================================================================

-- 1) El estado admite REFUNDED. Un CHECK no se "edita": se borra y se vuelve a crear con la regla nueva.
ALTER TABLE payments DROP CONSTRAINT ck_payments_status;
ALTER TABLE payments ADD CONSTRAINT ck_payments_status CHECK (status IN ('COMPLETED', 'FAILED', 'REFUNDED'));

-- 2) Cuándo se devolvió el dinero. NULL en todos los cobros que ya existen: ninguno está devuelto.
ALTER TABLE payments ADD COLUMN refunded_at TIMESTAMP(6) WITH TIME ZONE;

-- 3) La base de datos también vigila la regla (como V2 con decline_reason): REFUNDED <=> tiene fecha de devolución.
--    "<=>" = van JUNTAS: o las dos cosas, o ninguna. Un REFUNDED sin fecha, o un COMPLETED con fecha, es imposible.
ALTER TABLE payments ADD CONSTRAINT ck_payments_refunded_at CHECK (
    (status = 'REFUNDED' AND refunded_at IS NOT NULL)
    OR (status <> 'REFUNDED' AND refunded_at IS NULL)
);
