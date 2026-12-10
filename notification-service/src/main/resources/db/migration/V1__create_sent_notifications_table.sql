-- =====================================================================
-- V1: la BANDEJA DE ENVIADOS del Notification Service (base de datos PROPIA)
-- REGLA DE ORO: una vez aplicado, este archivo NO se modifica nunca.
-- =====================================================================

-- Una fila = "por este cobro devuelto ya le escribimos al cliente". Se apunta DESPUÉS de enviar el correo.
CREATE TABLE sent_notifications (
    event_id    UUID                        NOT NULL,  -- el eventId del PaymentRefunded que provocó el correo
    payment_id  UUID                        NOT NULL,  -- el cobro devuelto (NO es una FK: la tabla payments está en OTRA base de datos)
    order_id    UUID                        NOT NULL,
    recipient   VARCHAR(320)                NOT NULL,  -- 320 = el largo máximo de una dirección de correo
    subject     VARCHAR(200)                NOT NULL,
    sent_at     TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    -- La ENTRADA (Inbox): el mismo evento no se apunta dos veces.
    CONSTRAINT pk_sent_notifications PRIMARY KEY (event_id),
    -- La BUTACA (regla de negocio): un cobro devuelto = UN correo, aunque Pagos conteste con eventIds distintos.
    -- Hoy el único aviso es el del reembolso. Si llega otro tipo de aviso, una V2 cambiará esta regla.
    CONSTRAINT uk_sent_notifications_payment UNIQUE (payment_id)
);
