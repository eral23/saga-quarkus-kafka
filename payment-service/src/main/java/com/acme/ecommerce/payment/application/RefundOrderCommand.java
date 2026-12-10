package com.acme.ecommerce.payment.application;

import java.util.UUID;

/**
 * Comando de entrada del caso de uso "devolver el dinero de un pedido" (bloque 7d).
 * Desacopla la capa de aplicación de la clase generada por Avro (RefundPayment), igual que ChargeOrderCommand.
 * Sin importe: Pagos devuelve lo que cobró (quien sabe cuánto cobró es quien cobró).
 */
public record RefundOrderCommand(UUID orderId, UUID paymentId, String reason) {
}
