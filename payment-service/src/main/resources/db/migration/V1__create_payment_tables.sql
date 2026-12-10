-- =====================================================================
-- V1: tablas iniciales del Payment Service (base de datos PROPIA de Pagos)
-- REGLA DE ORO: una vez aplicado, este archivo NO se modifica nunca.
-- =====================================================================

CREATE TABLE payments (
    id           UUID                        NOT NULL,
    order_id     UUID                        NOT NULL,  -- viene del evento OrderCreated (NO es una FK: la tabla orders está en OTRA base de datos)
    customer_id  UUID                        NOT NULL,
    amount       NUMERIC(19, 4)              NOT NULL,
    currency     VARCHAR(3)                  NOT NULL,
    status       VARCHAR(20)                 NOT NULL,
    created_at   TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_payments PRIMARY KEY (id),
    -- Segunda defensa (regla de negocio): un pedido se cobra UNA sola vez, aunque lleguen eventos distintos.
    CONSTRAINT uk_payments_order UNIQUE (order_id),
    CONSTRAINT ck_payments_status CHECK (status IN ('COMPLETED', 'FAILED')),
    CONSTRAINT ck_payments_amount_positive CHECK (amount > 0)
);

-- Patrón Inbox: la "libreta" de eventos ya procesados (primera defensa contra duplicados).
CREATE TABLE processed_events (
    event_id      UUID                        NOT NULL,  -- el eventId del contrato
    event_type    VARCHAR(100)                NOT NULL,
    processed_at  TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_processed_events PRIMARY KEY (event_id)
);
