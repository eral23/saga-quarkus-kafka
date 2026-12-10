package com.acme.ecommerce.inventory.infrastructure.persistence.panache;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/** Línea de una reserva (tabla {@code stock_reservation_lines}). */
@Embeddable
public class ReservationLineEmbeddable {

    @Column(name = "product_id", nullable = false, length = 40)
    private String productId;

    @Column(name = "quantity", nullable = false)
    private int quantity;

    /** Solo para JPA. */
    protected ReservationLineEmbeddable() {
    }

    public ReservationLineEmbeddable(String productId, int quantity) {
        this.productId = productId;
        this.quantity = quantity;
    }

    public String getProductId() {
        return productId;
    }

    public int getQuantity() {
        return quantity;
    }
}
