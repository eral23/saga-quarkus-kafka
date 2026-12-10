package com.acme.ecommerce.payment.application;

import java.math.BigDecimal;
import java.util.UUID;

/** Comando de entrada del caso de uso de cobro. Desacopla la aplicación de las clases Avro. */
public record ChargeOrderCommand(UUID orderId, UUID customerId, BigDecimal amount, String currency) {
}
