-- =====================================================================
-- V2: bandeja de salida (patrón Outbox)
-- Cada evento se guarda aquí EN LA MISMA TRANSACCIÓN que el pedido.
-- El "cartero" (OutboxRelay) lo envía después a Kafka y rellena published_at.
-- REGLA DE ORO: una vez aplicado, este archivo NO se modifica nunca.
-- =====================================================================

CREATE TABLE outbox_events (
    id              UUID                        NOT NULL,  -- = eventId: el consumidor lo usa para la idempotencia
    aggregate_type  VARCHAR(50)                 NOT NULL,  -- de qué "cosa" habla el evento: 'Order'
    aggregate_id    UUID                        NOT NULL,  -- el orderId: será la KEY del mensaje en Kafka
    event_type      VARCHAR(100)                NOT NULL,  -- 'OrderCreated'
    payload         BYTEA                       NOT NULL,  -- el evento ya traducido a Avro (binario)
    created_at      TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    published_at    TIMESTAMP(6) WITH TIME ZONE,           -- NULL = pendiente de enviar
    CONSTRAINT pk_outbox_events PRIMARY KEY (id)
);

-- Índice PARCIAL: solo contiene las filas pendientes, así que sigue siendo pequeño
-- aunque la tabla acumule millones de eventos ya enviados.
CREATE INDEX ix_outbox_events_pending ON outbox_events (created_at, id) WHERE published_at IS NULL;
