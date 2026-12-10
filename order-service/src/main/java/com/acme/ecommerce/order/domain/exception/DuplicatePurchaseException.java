package com.acme.ecommerce.order.domain.exception;

import java.util.UUID;

/**
 * Otro clic, EXACTAMENTE a la vez, ya guardó un pedido con este mismo "número de cheque".
 * No es un error de nadie: basta con volver a intentarlo, y esta vez el pedido YA se encuentra.
 */
public class DuplicatePurchaseException extends RuntimeException {

    public DuplicatePurchaseException(UUID idempotencyKey, Throwable cause) {
        super("there is already an order with idempotency key " + idempotencyKey, cause);
    }
}
