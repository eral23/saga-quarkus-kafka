package com.acme.ecommerce.inventory.domain.model;

/**
 * Por qué el negocio dijo "no" a una reserva. Es el enum del DOMINIO: el del contrato Avro
 * (StockRejectionReason, con su UNKNOWN) se traduce en InventoryEventMapper con un switch exhaustivo.
 */
public enum RejectionReason {

    /** Algún producto no tiene unidades suficientes. */
    OUT_OF_STOCK,

    /** Algún producto no existe en el catálogo de Inventario. */
    UNKNOWN_PRODUCT
}
