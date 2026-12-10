package com.acme.ecommerce.payment.domain.model;

public enum PaymentStatus {
    /** El cobro se hizo. */
    COMPLETED,
    /** El negocio RECHAZÓ el cobro (ver DeclineReason). No es un error técnico: el sistema funcionó y dijo "no". */
    FAILED,
    /**
     * Se cobró y después se DEVOLVIÓ el dinero (bloque 7d: la compensación de un cobro que llegó tarde).
     * El estado habla de DÓNDE ESTÁ EL DINERO: COMPLETED = en nuestra caja; REFUNDED = de vuelta en la cuenta del cliente.
     */
    REFUNDED
}
