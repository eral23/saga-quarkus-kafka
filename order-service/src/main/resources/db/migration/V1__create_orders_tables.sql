-- =====================================================================
-- V1: tablas iniciales del Order Service (pedido + líneas)
-- REGLA DE ORO: una vez aplicado, este archivo NO se modifica nunca.
-- Cualquier cambio posterior va en un script nuevo (V2__..., V3__...).
-- =====================================================================

CREATE TABLE orders (
    id            UUID                        NOT NULL,
    customer_id   UUID                        NOT NULL,
    currency      VARCHAR(3)                  NOT NULL,
    status        VARCHAR(20)                 NOT NULL,
    total_amount  NUMERIC(19, 4)              NOT NULL,
    created_at    TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    updated_at    TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_orders PRIMARY KEY (id),
    CONSTRAINT ck_orders_status CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'CANCELLED')),
    CONSTRAINT ck_orders_total_positive CHECK (total_amount > 0)
);

-- Para GET /orders ("más nuevos primero"): ORDER BY created_at DESC, id
CREATE INDEX ix_orders_created_at_id ON orders (created_at DESC, id);

-- Contador de ids de las líneas. El INCREMENT BY 50 debe coincidir con allocationSize = 50 en OrderLineEntity.
CREATE SEQUENCE order_lines_seq START WITH 1 INCREMENT BY 50;

CREATE TABLE order_lines (
    id          BIGINT         NOT NULL,
    order_id    UUID           NOT NULL,
    product_id  VARCHAR(40)    NOT NULL,
    quantity    INTEGER        NOT NULL,
    unit_price  NUMERIC(19, 4) NOT NULL,
    CONSTRAINT pk_order_lines PRIMARY KEY (id),
    CONSTRAINT fk_order_lines_order FOREIGN KEY (order_id) REFERENCES orders (id),
    -- Defensa en profundidad: el dominio ya prohíbe productos repetidos; la BD también.
    -- (Además, este UNIQUE crea un índice que acelera "dame las líneas del pedido X".)
    CONSTRAINT uk_order_lines_order_product UNIQUE (order_id, product_id),
    CONSTRAINT ck_order_lines_quantity_positive CHECK (quantity > 0),
    CONSTRAINT ck_order_lines_unit_price_positive CHECK (unit_price > 0)
);
