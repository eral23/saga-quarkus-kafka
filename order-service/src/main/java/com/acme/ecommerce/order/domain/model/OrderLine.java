package com.acme.ecommerce.order.domain.model;

import com.acme.ecommerce.order.domain.exception.InvalidOrderException;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Línea de pedido. Value Object inmutable: se valida a sí mismo al construirse.
 */
public record OrderLine(String productId, int quantity, BigDecimal unitPrice) {

    public OrderLine {
        Objects.requireNonNull(productId, "productId must not be null");
        Objects.requireNonNull(unitPrice, "unitPrice must not be null");
        if (productId.isBlank()) {
            throw new InvalidOrderException("productId must not be blank");
        }
        if (quantity <= 0) {
            throw new InvalidOrderException("quantity must be positive for product " + productId);
        }
        if (unitPrice.signum() <= 0) {
            throw new InvalidOrderException("unitPrice must be positive for product " + productId);
        }
    }

    public BigDecimal lineTotal() {
        return unitPrice.multiply(BigDecimal.valueOf(quantity));
    }
}
