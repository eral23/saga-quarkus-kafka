-- =====================================================================
-- V1: tablas iniciales del Inventory Service (base de datos PROPIA de Inventario)
-- REGLA DE ORO: una vez aplicado, este archivo NO se modifica nunca.
-- =====================================================================

-- El estante: cuántas unidades de cada producto quedan disponibles para vender.
CREATE TABLE stock_items (
    product_id  VARCHAR(40) NOT NULL,           -- el SKU (p. ej. SKU-1001)
    available   INTEGER     NOT NULL,
    version     BIGINT      NOT NULL DEFAULT 0, -- bloqueo optimista (@Version)
    CONSTRAINT pk_stock_items PRIMARY KEY (product_id),
    -- Última red de seguridad: el stock NUNCA queda en negativo (ni por un bug ni por una carrera).
    CONSTRAINT ck_stock_items_available CHECK (available >= 0)
);

-- La libreta de decisiones: UNA reserva por pedido, como mucho.
CREATE TABLE stock_reservations (
    id                UUID                        NOT NULL,
    order_id          UUID                        NOT NULL,  -- viene del comando (NO es una FK: orders está en OTRA base de datos)
    status            VARCHAR(20)                 NOT NULL,
    rejection_reason  VARCHAR(50),
    rejection_detail  VARCHAR(500),
    created_at        TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    updated_at        TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_stock_reservations PRIMARY KEY (id),
    -- Segunda defensa (regla de negocio): un pedido se reserva UNA sola vez, aunque lleguen comandos distintos.
    CONSTRAINT uk_stock_reservations_order UNIQUE (order_id),
    CONSTRAINT ck_stock_reservations_status CHECK (status IN ('RESERVED', 'REJECTED', 'RELEASED')),
    -- REJECTED <=> tiene motivo (igual que FAILED en payments).
    CONSTRAINT ck_stock_reservations_rejection CHECK (
        (status = 'REJECTED' AND rejection_reason IS NOT NULL)
        OR (status <> 'REJECTED' AND rejection_reason IS NULL)
    )
);

-- Las líneas de cada reserva: el "ticket del guardarropa" (qué hay que devolver si llega ReleaseStock).
CREATE TABLE stock_reservation_lines (
    reservation_id  UUID        NOT NULL,
    product_id      VARCHAR(40) NOT NULL,  -- SIN FK a stock_items: una reserva REJECTED por UNKNOWN_PRODUCT
                                           -- guarda justamente un producto que NO existe
    quantity        INTEGER     NOT NULL,
    CONSTRAINT pk_stock_reservation_lines PRIMARY KEY (reservation_id, product_id),
    CONSTRAINT fk_stock_reservation_lines_reservation FOREIGN KEY (reservation_id) REFERENCES stock_reservations (id),
    CONSTRAINT ck_stock_reservation_lines_quantity CHECK (quantity > 0)
);

-- Patrón Inbox: la "libreta" de COMANDOS ya cumplidos (primera defensa contra duplicados).
-- Igual que processed_events en los otros servicios, pero aquí apunta commandIds.
CREATE TABLE processed_commands (
    command_id    UUID                        NOT NULL,  -- el commandId del contrato
    command_type  VARCHAR(100)                NOT NULL,
    processed_at  TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_processed_commands PRIMARY KEY (command_id)
);

-- Patrón Outbox: la bandeja de salida (igual que la de payment-service, con message_key).
CREATE TABLE outbox_events (
    id              UUID                        NOT NULL,  -- = eventId: el orquestador lo usa para la idempotencia
    aggregate_type  VARCHAR(50)                 NOT NULL,  -- 'Reservation'
    aggregate_id    UUID                        NOT NULL,  -- el id de la reserva
    message_key     VARCHAR(100)                NOT NULL,  -- la KEY en Kafka: el orderId
    event_type      VARCHAR(100)                NOT NULL,  -- 'StockReserved', 'StockRejected' o 'StockReleased'
    payload         BYTEA                       NOT NULL,  -- el evento ya traducido a Avro (binario)
    created_at      TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    published_at    TIMESTAMP(6) WITH TIME ZONE,           -- NULL = pendiente de enviar
    CONSTRAINT pk_outbox_events PRIMARY KEY (id)
);

-- Índice PARCIAL: solo las filas pendientes (sigue siendo pequeño aunque la tabla crezca).
CREATE INDEX ix_outbox_events_pending ON outbox_events (created_at, id) WHERE published_at IS NULL;
