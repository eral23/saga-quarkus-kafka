package com.acme.ecommerce.payment.domain.model;

import com.acme.ecommerce.payment.domain.exception.IllegalRefundException;
import com.acme.ecommerce.payment.domain.exception.InvalidPaymentException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Currency;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Cobro de un pedido y su resultado. Inmutable. */
public final class Payment {

    private final UUID id;
    private final UUID orderId;
    private final UUID customerId;
    private final BigDecimal amount;
    private final Currency currency;
    private final PaymentStatus status;
    private final DeclineReason declineReason;   // solo si status == FAILED
    private final Instant createdAt;
    private final Instant refundedAt;            // solo si status == REFUNDED

    private Payment(UUID id, UUID orderId, UUID customerId, BigDecimal amount, Currency currency,
                    PaymentStatus status, DeclineReason declineReason, Instant createdAt, Instant refundedAt) {
        this.id = id;
        this.orderId = orderId;
        this.customerId = customerId;
        this.amount = amount;
        this.currency = currency;
        this.status = status;
        this.declineReason = declineReason;
        this.createdAt = createdAt;
        this.refundedAt = refundedAt;
    }

    /**
     * Intenta cobrar el importe de un pedido:
     * <ul>
     * <li><b>Datos no válidos</b>: lanza {@code InvalidPaymentException}.</li>
     * <li><b>Importe superior al límite</b>: devuelve un pago FAILED.</li>
     * </ul>
     * La pasarela de pago está simulada mediante un límite por cobro.
     */
    public static Payment charge(UUID orderId, UUID customerId, BigDecimal amount, String currencyCode,
                                 BigDecimal maxAmountPerPayment, Clock clock) {
        Objects.requireNonNull(orderId, "orderId must not be null");
        Objects.requireNonNull(customerId, "customerId must not be null");
        Objects.requireNonNull(amount, "amount must not be null");
        Objects.requireNonNull(currencyCode, "currencyCode must not be null");
        Objects.requireNonNull(maxAmountPerPayment, "maxAmountPerPayment must not be null");
        Objects.requireNonNull(clock, "clock must not be null");

        // Validación de los datos.
        if (amount.signum() <= 0) {
            throw new InvalidPaymentException("amount must be positive for order " + orderId);
        }
        Currency currency = toCurrency(currencyCode, orderId);

        // Regla de negocio. A diferencia de equals, compareTo ignora la escala.
        if (amount.compareTo(maxAmountPerPayment) > 0) {
            return new Payment(UUID.randomUUID(), orderId, customerId, amount, currency,
                    PaymentStatus.FAILED, DeclineReason.AMOUNT_LIMIT_EXCEEDED, clock.instant(), null);
        }
        return new Payment(UUID.randomUUID(), orderId, customerId, amount, currency,
                PaymentStatus.COMPLETED, null, clock.instant(), null);
    }

    /** Reconstruye un cobro persistido, sin aplicar de nuevo las reglas de creación. */
    public static Payment restore(UUID id, UUID orderId, UUID customerId, BigDecimal amount, String currencyCode,
                                  PaymentStatus status, DeclineReason declineReason, Instant createdAt,
                                  Instant refundedAt) {
        return new Payment(id, orderId, customerId, amount, Currency.getInstance(currencyCode),
                status, declineReason, createdAt, refundedAt);
    }

    /**
     * Reembolsa el cobro según su estado:
     * <ul>
     * <li><b>COMPLETED</b>: devuelve una nueva instancia en estado REFUNDED.</li>
     * <li><b>REFUNDED</b>: devuelve la misma instancia, sin cambios.</li>
     * <li><b>FAILED</b>: lanza {@code IllegalRefundException}.</li>
     * </ul>
     */
    public Payment refund(UUID paymentId, Clock clock) {
        Objects.requireNonNull(paymentId, "paymentId must not be null");
        Objects.requireNonNull(clock, "clock must not be null");
        if (!id.equals(paymentId)) {
            throw new IllegalRefundException("refund asks for payment " + paymentId + " but order " + orderId
                    + " was charged with payment " + id);
        }
        return switch (status) {
            case COMPLETED -> new Payment(id, orderId, customerId, amount, currency,
                    PaymentStatus.REFUNDED, null, createdAt, clock.instant());
            case REFUNDED -> this;
            case FAILED -> throw new IllegalRefundException("payment " + id + " of order " + orderId
                    + " was never charged (FAILED): there is nothing to refund");
        };
    }

    /** Traduce un código de moneda no válido a una excepción de dominio. */
    private static Currency toCurrency(String currencyCode, UUID orderId) {
        try {
            return Currency.getInstance(currencyCode);
        } catch (IllegalArgumentException e) {
            throw new InvalidPaymentException("unknown currency '" + currencyCode + "' for order " + orderId);
        }
    }

    public boolean isCompleted() {
        return status == PaymentStatus.COMPLETED;
    }

    public boolean isRefunded() {
        return status == PaymentStatus.REFUNDED;
    }

    /** Fecha del reembolso; vacía si no se ha reembolsado. */
    public Optional<Instant> getRefundedAt() {
        return Optional.ofNullable(refundedAt);
    }

    public UUID getId() {
        return id;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public Currency getCurrency() {
        return currency;
    }

    public PaymentStatus getStatus() {
        return status;
    }

    /** Motivo del rechazo; vacío si el cobro se realizó. */
    public Optional<DeclineReason> getDeclineReason() {
        return Optional.ofNullable(declineReason);
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
