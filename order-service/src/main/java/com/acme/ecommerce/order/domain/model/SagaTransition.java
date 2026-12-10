package com.acme.ecommerce.order.domain.model;

import java.util.Objects;

/**
 * El resultado de leer una noticia: en qué paso queda la saga y qué hay que HACER ahora.
 *
 * @param saga   la saga después de la noticia (la MISMA si no cambió nada)
 * @param action lo que el orquestador debe ejecutar (NONE si era una noticia repetida)
 */
public record SagaTransition(OrderSaga saga, SagaAction action) {

    public SagaTransition {
        Objects.requireNonNull(saga, "saga must not be null");
        Objects.requireNonNull(action, "action must not be null");
    }

    /** ¿Hay algo que hacer (y que guardar)? */
    public boolean hasAction() {
        return action != SagaAction.NONE;
    }
}
