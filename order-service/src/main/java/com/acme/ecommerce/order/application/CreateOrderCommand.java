package com.acme.ecommerce.order.application;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Comando de entrada del caso de uso "crear pedido".
 * Desacopla la capa de aplicación de los DTOs generados por OpenAPI.
 */
public record CreateOrderCommand(UUID customerId, String currency, List<Line> lines) {

    public CreateOrderCommand {
        lines = List.copyOf(lines);
    }

    public record Line(String productId, int quantity, BigDecimal unitPrice) {
    }
}
