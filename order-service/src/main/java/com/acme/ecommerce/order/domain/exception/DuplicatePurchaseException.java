package com.acme.ecommerce.order.domain.exception;

import java.util.UUID;

/** Se lanza cuando una petición concurrente ya registró un pedido con la misma clave de idempotencia. */
public class DuplicatePurchaseException extends RuntimeException {

    public DuplicatePurchaseException(UUID idempotencyKey, Throwable cause) {
        super("there is already an order with idempotency key " + idempotencyKey, cause);
    }
}
