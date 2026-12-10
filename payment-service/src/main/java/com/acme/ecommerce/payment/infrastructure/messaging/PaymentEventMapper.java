package com.acme.ecommerce.payment.infrastructure.messaging;

import com.acme.ecommerce.payment.domain.model.DeclineReason;
import com.acme.ecommerce.payment.domain.model.Payment;
import com.acme.ecommerce.payment.events.PaymentCompleted;
import com.acme.ecommerce.payment.events.PaymentFailed;
import com.acme.ecommerce.payment.events.PaymentFailureReason;
import com.acme.ecommerce.payment.events.PaymentRefunded;
import jakarta.enterprise.context.ApplicationScoped;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Traduce el dominio (Payment) a los contratos de los eventos (generados desde los .avsc).
 * Está en el paquete "messaging" y NO en "kafka": no usa nada de Kafka, solo traduce.
 * (En order-service, OrderEventMapper está en "kafka": es el olor que encontramos en el repaso.)
 */
@ApplicationScoped
public class PaymentEventMapper {

    /** El contrato fija SIEMPRE 4 decimales para el dinero: decimal(19, 4). */
    static final int AVRO_MONEY_SCALE = 4;

    public PaymentCompleted toPaymentCompleted(Payment payment, UUID eventId) {
        if (!payment.isCompleted()) {
            throw new IllegalArgumentException("Payment " + payment.getId() + " is not COMPLETED");
        }
        return PaymentCompleted.newBuilder()
                .setEventId(eventId)
                .setOccurredAt(payment.getCreatedAt())
                .setPaymentId(payment.getId())
                .setOrderId(payment.getOrderId())
                .setAmount(toAvroMoney(payment.getAmount()))
                .setCurrency(payment.getCurrency().getCurrencyCode())
                .build();
    }

    public PaymentFailed toPaymentFailed(Payment payment, UUID eventId) {
        DeclineReason reason = payment.getDeclineReason()
                .orElseThrow(() -> new IllegalArgumentException("Payment " + payment.getId() + " is not FAILED"));
        return PaymentFailed.newBuilder()
                .setEventId(eventId)
                .setOccurredAt(payment.getCreatedAt())
                .setOrderId(payment.getOrderId())
                .setReason(toContract(reason))
                .setDetail(detailOf(payment, reason))
                .build();
    }

    /**
     * Bloque 7d: el dinero se devolvió. occurredAt = CUÁNDO SE DEVOLVIÓ (no cuándo se cobró).
     * Lleva el customerId para que notification-service pueda avisar al cliente por correo.
     */
    public PaymentRefunded toPaymentRefunded(Payment payment, UUID eventId) {
        Instant refundedAt = payment.getRefundedAt()
                .orElseThrow(() -> new IllegalArgumentException("Payment " + payment.getId() + " is not REFUNDED"));
        return PaymentRefunded.newBuilder()
                .setEventId(eventId)
                .setOccurredAt(refundedAt)
                .setPaymentId(payment.getId())
                .setOrderId(payment.getOrderId())
                .setCustomerId(payment.getCustomerId())
                .setAmount(toAvroMoney(payment.getAmount()))
                .setCurrency(payment.getCurrency().getCurrencyCode())
                .build();
    }

    /**
     * Dominio -> contrato. Un switch EXHAUSTIVO (sin default): si mañana alguien añade CUSTOMER_BLOCKED
     * a DeclineReason y se olvida del contrato, esto NO COMPILA. El compilador nos recuerda el .avsc.
     */
    static PaymentFailureReason toContract(DeclineReason reason) {
        return switch (reason) {
            case AMOUNT_LIMIT_EXCEEDED -> PaymentFailureReason.AMOUNT_LIMIT_EXCEEDED;
        };
    }

    /** Texto para PERSONAS (logs, soporte). El código de los consumidores decide con "reason", nunca con esto. */
    private static String detailOf(Payment payment, DeclineReason reason) {
        String amount = payment.getAmount().toPlainString() + " " + payment.getCurrency().getCurrencyCode();
        return switch (reason) {
            case AMOUNT_LIMIT_EXCEEDED -> "The amount " + amount + " exceeds the maximum allowed per payment";
        };
    }

    /** 115.3 -> 115.3000. setScale SIN redondeo: si sobrara un decimal, excepción en vez de cambiar el importe. */
    private static BigDecimal toAvroMoney(BigDecimal amount) {
        return amount.setScale(AVRO_MONEY_SCALE);
    }
}
