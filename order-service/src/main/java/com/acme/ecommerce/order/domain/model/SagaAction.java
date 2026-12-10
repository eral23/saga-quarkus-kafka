package com.acme.ecommerce.order.domain.model;

/**
 * Lo que el director tiene que HACER después de leer una noticia. El dominio solo DECIDE la acción;
 * quien la ejecuta (enviar un comando, aprobar el pedido...) es el orquestador, en la capa de aplicación.
 */
public enum SagaAction {

    /** Enviar ReserveStock a Inventario (el primer paso). */
    RESERVE_STOCK,

    /** Enviar ChargePayment a Pagos. */
    CHARGE_PAYMENT,

    /** Enviar ReleaseStock a Inventario (compensación). */
    RELEASE_STOCK,

    /** Aprobar el pedido (fin feliz). */
    APPROVE_ORDER,

    /** Rechazar el pedido (fin triste). */
    REJECT_ORDER,

    /**
     * Bloque 7d: llegó un cobro TARDÍO para un pedido que se está rechazando (el sereno ya se había rendido).
     * Abrir una página en el libro de devoluciones (si no existe ya) y enviar RefundPayment a Pagos (compensación).
     */
    REFUND_PAYMENT,

    /** Nada: era una noticia REPETIDA (Kafka la entregó otra vez, o el participante repitió su respuesta). */
    NONE
}
