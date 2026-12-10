package com.acme.ecommerce.order.domain.port;

import com.acme.ecommerce.order.domain.model.Order;
import com.acme.ecommerce.order.domain.model.Refund;

import java.util.UUID;

/** Puerto de salida para enviar comandos a los participantes de la saga. */
public interface SagaCommandPublisher {

    /** Solicita a inventory-service la reserva del stock. */
    void sendReserveStock(Order order);

    /** Solicita a payment-service el cobro. */
    void sendChargePayment(Order order);

    /** Solicita a inventory-service la liberación del stock (compensación). */
    void sendReleaseStock(UUID orderId);

    /** Solicita a payment-service el reembolso (compensación). */
    void sendRefundPayment(Refund refund);
}
