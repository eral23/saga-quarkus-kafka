package com.acme.ecommerce.notification.domain.model;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

/**
 * Reembolso notificado por payment-service, independiente del contrato Avro.
 * @param eventId    identificador del evento, distinto en cada reenvío
 * @param orderId    pedido
 * @param paymentId  cobro reembolsado
 * @param customerId cliente al que se notifica
 * @param amount     importe reembolsado
 * @param currency   código ISO 4217
 */
public record RefundedPayment(UUID eventId, UUID orderId, UUID paymentId, UUID customerId,
                              BigDecimal amount, String currency) {

    public RefundedPayment {
        Objects.requireNonNull(eventId, "eventId must not be null");
        Objects.requireNonNull(orderId, "orderId must not be null");
        Objects.requireNonNull(paymentId, "paymentId must not be null");
        Objects.requireNonNull(customerId, "customerId must not be null");
        Objects.requireNonNull(amount, "amount must not be null");
        Objects.requireNonNull(currency, "currency must not be null");
    }
}
