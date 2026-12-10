-- =====================================================================
-- V3: bloqueo optimista del pedido (Módulo 4, saga)
-- Cada UPDATE de un pedido suma 1 a "version" y comprueba la versión que leyó:
--   UPDATE orders SET status = ?, updated_at = ?, version = 1 WHERE id = ? AND version = 0
-- Si otro lo cambió antes (0 filas actualizadas), Hibernate lanza OptimisticLockException.
-- DEFAULT 0: los pedidos que ya existen empiezan en la versión 0.
-- =====================================================================

ALTER TABLE orders ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
