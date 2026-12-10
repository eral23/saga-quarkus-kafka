package com.acme.ecommerce.notification.domain.exception;

import java.util.UUID;

/**
 * Los datos de la noticia son imposibles (moneda inexistente, importe no positivo, decimales de más...).
 * Fallo PERMANENTE: reintentar no sirve, fallaría igual siempre -> abortOn -> DLQ.
 */
public class InvalidNotificationException extends RuntimeException {

    public InvalidNotificationException(UUID orderId, String problem) {
        super("Refund email for order " + orderId + ": " + problem);
    }
}
