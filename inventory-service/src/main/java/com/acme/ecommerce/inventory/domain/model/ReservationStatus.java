package com.acme.ecommerce.inventory.domain.model;

/** Estados de una reserva. */
public enum ReservationStatus {

    /** Stock apartado para el pedido. */
    RESERVED,

    /** Reserva rechazada: no se apartó stock. */
    REJECTED,

    /** Stock liberado (compensación). */
    RELEASED
}
