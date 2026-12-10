package com.acme.ecommerce.notification.domain.exception;

import java.util.UUID;

/** Datos de notificación no válidos. Es un fallo permanente: se envía a la DLQ. */
public class InvalidNotificationException extends RuntimeException {

    public InvalidNotificationException(UUID orderId, String problem) {
        super("Refund email for order " + orderId + ": " + problem);
    }
}
