-- =====================================================================
-- V7 (Módulo 4, bloque 7d): el LIBRO DE DEVOLUCIONES de Ana.
-- Un cobro llegó TARDE (el sereno ya se había rendido y el pedido se rechaza): hay que pedir a Pagos que
-- devuelva el dinero, y RECORDAR que lo pedimos, para:
--   1) que el sereno insista si Pagos no contesta (una compensación nunca se abandona),
--   2) marcarlo como hecho cuando llegue PaymentRefunded,
--   3) no pedir 4 reembolsos si llegan 4 PaymentCompleted.
-- Es OTRO libro, no un paso más de la saga: la página de la saga sigue su camino hacia REJECTED.
-- =====================================================================
CREATE TABLE order_refunds (
    order_id    UUID                        NOT NULL,
    payment_id  UUID                        NOT NULL,          -- el cobro a devolver (lo anunció PaymentCompleted)
    status      VARCHAR(20)                 NOT NULL,          -- PENDING / DONE (REFUNDED es una palabra de Pagos)
    reason      VARCHAR(200)                NOT NULL,          -- para personas y para el comando RefundPayment
    timeouts    INTEGER                     NOT NULL DEFAULT 0,
    created_at  TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    updated_at  TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    version     BIGINT                      NOT NULL DEFAULT 0,   -- bloqueo optimista (@Version)
    -- UNA página por pedido: la clave ES el orderId (la red de seguridad contra dos reembolsos del mismo pedido).
    CONSTRAINT pk_order_refunds PRIMARY KEY (order_id),
    CONSTRAINT fk_order_refunds_order FOREIGN KEY (order_id) REFERENCES orders (id),
    CONSTRAINT ck_order_refunds_status CHECK (status IN ('PENDING', 'DONE')),
    CONSTRAINT ck_order_refunds_timeouts CHECK (timeouts >= 0)
);

-- Índice PARCIAL de los reembolsos PENDING, por antigüedad: el cajón del sereno en ESTE libro
-- (como ix_order_sagas_unfinished en V5). Los DONE (casi todos, con el tiempo) no ocupan sitio aquí.
CREATE INDEX ix_order_refunds_pending ON order_refunds (updated_at) WHERE status = 'PENDING';
