package com.acme.ecommerce.inventory.domain.model;

/** En qué punto está la reserva de un pedido. */
public enum ReservationStatus {

    /** Las unidades están APARTADAS para el pedido (ya no se pueden vender a otro). */
    RESERVED,

    /** No se apartó NADA (todo o nada): faltaba stock o algún producto no existe. */
    REJECTED,

    /** Las unidades volvieron al estante (compensación). También la "lápida" de un pedido sin reserva. */
    RELEASED
}
