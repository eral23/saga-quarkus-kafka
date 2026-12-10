package com.acme.ecommerce.order.domain.port;

import com.acme.ecommerce.order.domain.model.Order;
import com.acme.ecommerce.order.domain.model.Refund;

import java.util.UUID;

/**
 * Puerto de salida (Hexagonal): las ÓRDENES que el director de orquesta da a los participantes de la saga.
 * El orquestador no sabe si detrás hay un Outbox, Kafka o una paloma mensajera.
 */
public interface SagaCommandPublisher {

    /** A Inventario: aparta el stock de las líneas de este pedido. */
    void sendReserveStock(Order order);

    /** A Pagos: cobra este pedido. */
    void sendChargePayment(Order order);

    /** A Inventario (compensación): devuelve al estante lo que apartaste para este pedido. */
    void sendReleaseStock(UUID orderId);

    /** A Pagos (compensación, bloque 7d): devuelve el cobro apuntado en esta página del libro de devoluciones. */
    void sendRefundPayment(Refund refund);
}
