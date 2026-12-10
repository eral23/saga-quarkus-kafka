package com.acme.ecommerce.inventory.domain.model;

import com.acme.ecommerce.inventory.domain.exception.InvalidReservationException;

/** Producto y cantidad a reservar. Valida sus datos al construirse. */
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
