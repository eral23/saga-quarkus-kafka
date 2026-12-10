package com.acme.ecommerce.inventory.domain.model;

import java.util.Objects;

/** Stock disponible de un producto. Inmutable. */
public final class StockItem {

    private final String productId;
    private final int available;

    public StockItem(String productId, int available) {
        if (productId == null || productId.isBlank()) {
            throw new IllegalArgumentException("productId must not be blank");
        }
        if (available < 0) {
            throw new IllegalArgumentException("available must not be negative for product " + productId);
        }
        this.productId = productId;
        this.available = available;
    }

    /** Indica si hay stock suficiente. */
    public boolean canSupply(int quantity) {
        return available >= quantity;
    }

    /** Descuenta unidades del stock. */
    public StockItem take(int quantity) {
        requirePositive(quantity);
        if (!canSupply(quantity)) {
            throw new IllegalStateException("Cannot take " + quantity + " units of " + productId
                    + ": only " + available + " available");
        }
        return new StockItem(productId, available - quantity);
    }

    /** Devuelve unidades al stock. */
    public StockItem giveBack(int quantity) {
        requirePositive(quantity);
        return new StockItem(productId, Math.addExact(available, quantity));
    }

    private void requirePositive(int quantity) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("quantity must be positive for product " + productId);
        }
    }

    public String getProductId() {
        return productId;
    }

    public int getAvailable() {
        return available;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof StockItem other && available == other.available && productId.equals(other.productId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(productId, available);
    }

    @Override
    public String toString() {
        return "StockItem[" + productId + ", available=" + available + "]";
    }
}
