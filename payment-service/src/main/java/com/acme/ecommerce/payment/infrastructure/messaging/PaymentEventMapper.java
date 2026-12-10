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

/** Convierte los pagos del dominio en eventos Avro. */
@ApplicationScoped
public class PaymentEventMapper {

    /** Escala definida en el contrato Avro: decimal(19, 4). */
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

    /** occurredAt corresponde a la fecha del reembolso. */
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

    /** Switch exhaustivo: un motivo nuevo obliga a definir su equivalente en el contrato. */
    static PaymentFailureReason toContract(DeclineReason reason) {
        return switch (reason) {
            case AMOUNT_LIMIT_EXCEEDED -> PaymentFailureReason.AMOUNT_LIMIT_EXCEEDED;
        };
    }

    /** Descripción legible del rechazo, solo informativa. */
    private static String detailOf(Payment payment, DeclineReason reason) {
        String amount = payment.getAmount().toPlainString() + " " + payment.getCurrency().getCurrencyCode();
        return switch (reason) {
            case AMOUNT_LIMIT_EXCEEDED -> "The amount " + amount + " exceeds the maximum allowed per payment";
        };
    }

    /** Ajusta la escala del importe sin redondear. */
    private static BigDecimal toAvroMoney(BigDecimal amount) {
        return amount.setScale(AVRO_MONEY_SCALE);
    }
}
