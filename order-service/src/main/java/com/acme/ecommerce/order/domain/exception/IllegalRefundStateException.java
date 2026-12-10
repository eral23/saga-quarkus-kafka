package com.acme.ecommerce.order.domain.exception;

import java.util.UUID;

/**
 * Llegó una noticia IMPOSIBLE para el libro de devoluciones: p. ej. un PaymentRefunded de un cobro (paymentId)
 * distinto del que pedimos devolver. No es una noticia repetida (esas se ignoran): es una CONTRADICCIÓN.
 * Fallo PERMANENTE: reintentar no la arregla -> DLQ, para que una persona lo revise.
 */
public class IllegalRefundStateException extends DomainException {

    private final UUID orderId;

    public IllegalRefundStateException(UUID orderId, String message) {
        super("Refund of order " + orderId + ": " + message);
        this.orderId = orderId;
    }

    public UUID getOrderId() {
        return orderId;
    }
}
