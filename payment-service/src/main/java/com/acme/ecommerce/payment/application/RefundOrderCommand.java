package com.acme.ecommerce.payment.application;

import java.util.UUID;

/** Comando de entrada del caso de uso de reembolso. Desacopla la aplicación de las clases Avro. */
public record RefundOrderCommand(UUID orderId, UUID paymentId, String reason) {
}
