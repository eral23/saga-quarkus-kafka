-- =====================================================================
-- V2: el motivo de un cobro RECHAZADO (Módulo 4, la saga)
-- No tocamos V1 (ya está aplicado): los cambios siempre van en una versión NUEVA.
-- =====================================================================

-- NULL en los cobros COMPLETED (incluidos todos los que ya existen): no hay motivo de rechazo.
ALTER TABLE payments ADD COLUMN decline_reason VARCHAR(50);

-- La base de datos también vigila la regla: FAILED <=> tiene motivo.
-- (Un FAILED sin motivo, o un COMPLETED con motivo, sería un dato imposible.)
ALTER TABLE payments ADD CONSTRAINT ck_payments_decline_reason CHECK (
    (status = 'FAILED' AND decline_reason IS NOT NULL)
    OR (status <> 'FAILED' AND decline_reason IS NULL)
);
