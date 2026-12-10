-- =====================================================================
-- V5 (Módulo 4, bloque 6e): la "memoria" del director de orquesta.
-- Una fila por pedido: en qué paso va su saga. Así, si Order Service se reinicia a mitad de una saga,
-- al volver sabe exactamente por dónde iba (la partitura no se pierde).
-- =====================================================================
CREATE TABLE order_sagas (
    order_id          UUID                        NOT NULL,
    step              VARCHAR(30)                 NOT NULL,
    rejection_reason  VARCHAR(200),                          -- p. ej. 'stock: OUT_OF_STOCK' (para personas)
    created_at        TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    updated_at        TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    version           BIGINT                      NOT NULL DEFAULT 0,   -- bloqueo optimista (@Version)
    CONSTRAINT pk_order_sagas PRIMARY KEY (order_id),
    -- Aquí SÍ hay FK: la saga y el pedido viven en la MISMA base de datos (la de Order Service).
    CONSTRAINT fk_order_sagas_order FOREIGN KEY (order_id) REFERENCES orders (id),
    CONSTRAINT ck_order_sagas_step CHECK (step IN
        ('RESERVING_STOCK', 'CHARGING_PAYMENT', 'RELEASING_STOCK', 'APPROVED', 'REJECTED'))
);

-- Índice PARCIAL de las sagas SIN terminar, por antigüedad. Lo usará el bloque 7 (timeouts):
-- "¿qué sagas llevan más de X minutos esperando una respuesta?"
CREATE INDEX ix_order_sagas_unfinished ON order_sagas (updated_at) WHERE step NOT IN ('APPROVED', 'REJECTED');
