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

/**
 * Un intento de cobro, con su resultado: COMPLETED (cobrado) o FAILED (rechazado por el negocio).
 * Desde el bloque 7d, un cobro COMPLETED también puede DEVOLVERSE: REFUNDED.
 * Inmutable, igual que Order en order-service: se crea con una fábrica y no tiene setters.
 * (Es código PROPIO de Pagos: no comparte clases de dominio con order-service.)
 */
public final class Payment {

    private final UUID id;
    private final UUID orderId;
    private final UUID customerId;
    private final BigDecimal amount;
    private final Currency currency;
    private final PaymentStatus status;
    private final DeclineReason declineReason;   // solo si status == FAILED; si no, null
    private final Instant createdAt;
    private final Instant refundedAt;            // solo si status == REFUNDED; si no, null (bloque 7d)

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
     * Intenta cobrar el importe de un pedido. Hay DOS tipos de "no", y son muy distintos:
     * <ul>
     *   <li><b>Datos imposibles</b> (importe 0 o negativo, moneda inexistente): el mensaje está ROTO.
     *       Lanza InvalidPaymentException -> no se reintenta -> va a la DLQ.</li>
     *   <li><b>Rechazo del negocio</b> (el importe supera el límite): los datos están BIEN, pero la respuesta es "no".
     *       NO lanza nada: devuelve un Payment FAILED, que se guarda y (bloque 4b) se anuncia con PaymentFailed.</li>
     * </ul>
     * En la vida real, el "no" del negocio lo da la pasarela de pago (fondos insuficientes, tarjeta bloqueada...).
     * Aquí lo simulamos con un límite por cobro, igual para todas las monedas (una simplificación).
     */
    public static Payment charge(UUID orderId, UUID customerId, BigDecimal amount, String currencyCode,
                                 BigDecimal maxAmountPerPayment, Clock clock) {
        Objects.requireNonNull(orderId, "orderId must not be null");
        Objects.requireNonNull(customerId, "customerId must not be null");
        Objects.requireNonNull(amount, "amount must not be null");
        Objects.requireNonNull(currencyCode, "currencyCode must not be null");
        Objects.requireNonNull(maxAmountPerPayment, "maxAmountPerPayment must not be null");
        Objects.requireNonNull(clock, "clock must not be null");

        // 1) ¿Los datos son posibles? Si no, el mensaje está roto (fallo PERMANENTE -> DLQ).
        if (amount.signum() <= 0) {
            throw new InvalidPaymentException("amount must be positive for order " + orderId);
        }
        Currency currency = toCurrency(currencyCode, orderId);

        // 2) Los datos están bien: ahora decide el NEGOCIO. compareTo, ¡nunca equals! (5000 vs 5000.0000)
        if (amount.compareTo(maxAmountPerPayment) > 0) {
            return new Payment(UUID.randomUUID(), orderId, customerId, amount, currency,
                    PaymentStatus.FAILED, DeclineReason.AMOUNT_LIMIT_EXCEEDED, clock.instant(), null);
        }
        return new Payment(UUID.randomUUID(), orderId, customerId, amount, currency,
                PaymentStatus.COMPLETED, null, clock.instant(), null);
    }

    /**
     * Reconstruye un cobro GUARDADO (desde la base de datos). No aplica las reglas de creación:
     * el cobro ya se decidió en su día (p. ej. aunque hoy cambie el límite, un FAILED sigue siendo FAILED).
     */
    public static Payment restore(UUID id, UUID orderId, UUID customerId, BigDecimal amount, String currencyCode,
                                  PaymentStatus status, DeclineReason declineReason, Instant createdAt,
                                  Instant refundedAt) {
        return new Payment(id, orderId, customerId, amount, Currency.getInstance(currencyCode),
                status, declineReason, createdAt, refundedAt);
    }

    /**
     * DEVUELVE el dinero de este cobro: la compensación de un cobro que llegó tarde (bloque 7d).
     * Las tres respuestas de siempre, según DÓNDE ESTÁ EL DINERO:
     * <ul>
     *   <li><b>COMPLETED</b> (está en nuestra caja): se devuelve. Devuelve un Payment NUEVO, REFUNDED.</li>
     *   <li><b>REFUNDED</b> (ya se devolvió): nada que hacer. Devuelve ESTE MISMO cobro, sin cambios:
     *       quien llama repite la respuesta, pero el dinero NO se devuelve dos veces.</li>
     *   <li><b>FAILED</b> (nunca se cobró): contradicción. Nunca anunciamos "cobrado", así que nadie debería
     *       pedir este reembolso -> IllegalRefundException -> DLQ.</li>
     * </ul>
     * Y si {@code paymentId} no es el de ESTE cobro, también es una contradicción.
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

    /** Currency.getInstance("XYZ") lanza IllegalArgumentException: la traducimos a NUESTRA excepción de dominio. */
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

    /** Vacío si no se ha devuelto; cuándo se devolvió, si está REFUNDED. */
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

    /** Vacío si el cobro se hizo; el motivo, si el negocio lo rechazó. */
    public Optional<DeclineReason> getDeclineReason() {
        return Optional.ofNullable(declineReason);
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
