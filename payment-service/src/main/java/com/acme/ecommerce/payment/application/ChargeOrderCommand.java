package com.acme.ecommerce.payment.application;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Comando de entrada del caso de uso "cobrar un pedido".
 * Desacopla la capa de aplicación de la clase generada por Avro (desde el bloque 6d, ChargePayment;
 * antes, OrderCreated: el caso de uso NO cambió, solo cambió quién lo llama).
 */
public record ChargeOrderCommand(UUID orderId, UUID customerId, BigDecimal amount, String currency) {
}
