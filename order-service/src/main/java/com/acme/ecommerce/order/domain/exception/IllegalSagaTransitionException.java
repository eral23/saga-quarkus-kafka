package com.acme.ecommerce.order.domain.exception;

import com.acme.ecommerce.order.domain.model.SagaStep;

import java.util.UUID;

/**
 * Llegó a la saga una noticia IMPOSIBLE en su paso actual (p. ej. un PaymentCompleted cuando nunca pedimos cobrar).
 * No es una noticia repetida (esas se ignoran): es una CONTRADICCIÓN.
 * Fallo PERMANENTE: reintentar no la arregla -> DLQ, para que una persona lo revise.
 * (Desde el bloque 7d, un cobro que llega TARDE a un pedido que se rechaza ya no es un error: es un reembolso.)
 */
public class IllegalSagaTransitionException extends DomainException {

    private final UUID orderId;
    private final SagaStep step;
    private final String news;

    public IllegalSagaTransitionException(UUID orderId, SagaStep step, String news) {
        super("Saga of order " + orderId + " cannot accept " + news + " in step " + step);
        this.orderId = orderId;
        this.step = step;
        this.news = news;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public SagaStep getStep() {
        return step;
    }

    public String getNews() {
        return news;
    }
}
