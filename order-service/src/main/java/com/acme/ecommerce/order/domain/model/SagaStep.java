package com.acme.ecommerce.order.domain.model;

/**
 * En qué paso está la saga de un pedido: la "página de la partitura" por la que va el director.
 * Orden de los pasos (bloque 6a): primero reservar (fácil de deshacer), al final cobrar (el pivote).
 */
public enum SagaStep {

    /** Se pidió ReserveStock a Inventario; esperando StockReserved o StockRejected. */
    RESERVING_STOCK,

    /** El stock está apartado y se pidió ChargePayment a Pagos; esperando PaymentCompleted o PaymentFailed. */
    CHARGING_PAYMENT,

    /** El cobro falló: se pidió ReleaseStock (COMPENSACIÓN); esperando StockReleased. */
    RELEASING_STOCK,

    /** Fin feliz: stock reservado y cobrado. El pedido queda APPROVED. */
    APPROVED,

    /** Fin triste: no había stock, o el cobro falló y el stock ya se devolvió. El pedido queda REJECTED. */
    REJECTED
}
