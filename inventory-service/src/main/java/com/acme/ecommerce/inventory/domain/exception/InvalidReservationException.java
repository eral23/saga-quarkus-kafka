package com.acme.ecommerce.inventory.domain.exception;

/**
 * Solicitud de reserva no válida. Es un fallo permanente: se envía a la DLQ.
 * La falta de stock no es un error: produce una reserva REJECTED.
 */
public class InvalidReservationException extends RuntimeException {

    public InvalidReservationException(String message) {
        super(message);
    }
}
