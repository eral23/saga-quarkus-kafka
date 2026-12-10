package com.acme.ecommerce.inventory.domain.model;

import com.acme.ecommerce.inventory.domain.exception.InvalidReservationException;

/**
 * Un producto y cuántas unidades reservar. El constructor compacto vigila que los datos sean POSIBLES
 * (defensa en profundidad: Kafka no pasa por ningún filtro de contrato como el de OpenAPI).
 */
public record ReservationLine(String productId, int quantity) {

    public ReservationLine {
        if (productId == null || productId.isBlank()) {
            throw new InvalidReservationException("productId must not be blank");
        }
        if (quantity <= 0) {
            throw new InvalidReservationException("quantity must be positive for product " + productId);
        }
    }
}
