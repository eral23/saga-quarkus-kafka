-- =====================================================================
-- V4 (Módulo 4, bloque 6d): Pagos deja de escuchar EVENTOS (OrderCreated) y obedece COMANDOS (ChargePayment).
-- El Inbox es la misma libreta, pero ahora apunta commandIds: le cambiamos el nombre para que no mienta.
-- No tocamos V1 (ya está aplicado): un cambio siempre va en una versión NUEVA.
-- RENAME no borra nada: las filas antiguas (eventIds de OrderCreated) se quedan, con su tipo 'OrderCreated'.
-- =====================================================================
ALTER TABLE processed_events RENAME TO processed_commands;
ALTER TABLE processed_commands RENAME COLUMN event_id TO command_id;
ALTER TABLE processed_commands RENAME COLUMN event_type TO command_type;
ALTER TABLE processed_commands RENAME CONSTRAINT pk_processed_events TO pk_processed_commands;
