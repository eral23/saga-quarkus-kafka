package com.acme.ecommerce.order.domain.exception;

import com.acme.ecommerce.order.domain.model.SagaStep;

import java.util.UUID;

/** Evento incompatible con el paso actual de la saga. Es un fallo permanente: se envía a la DLQ. */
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
