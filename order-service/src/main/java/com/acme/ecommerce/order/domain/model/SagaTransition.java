package com.acme.ecommerce.order.domain.model;

import java.util.Objects;

/**
 * Resultado de procesar un evento de la saga.
 * @param saga   estado de la saga tras el evento
 * @param action acción que debe ejecutar el orquestador
 */
public record SagaTransition(OrderSaga saga, SagaAction action) {

    public SagaTransition {
        Objects.requireNonNull(saga, "saga must not be null");
        Objects.requireNonNull(action, "action must not be null");
    }

    /** Indica si hay una acción que ejecutar. */
    public boolean hasAction() {
        return action != SagaAction.NONE;
    }
}
