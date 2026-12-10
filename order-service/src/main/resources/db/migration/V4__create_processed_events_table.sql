-- =====================================================================
-- V4: Inbox de Order Service (Módulo 4, saga)
-- La "libreta" de los eventos de Pagos ya procesados (PaymentCompleted / PaymentFailed).
-- Misma idea que en payment-service: el eventId del contrato es la PRIMARY KEY,
-- así que dos copias del mismo evento nunca se pueden apuntar dos veces.
-- =====================================================================

CREATE TABLE processed_events (
    event_id      UUID                        NOT NULL,  -- el eventId del contrato
    event_type    VARCHAR(100)                NOT NULL,
    processed_at  TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_processed_events PRIMARY KEY (event_id)
);
