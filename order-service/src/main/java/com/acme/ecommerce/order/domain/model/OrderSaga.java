package com.acme.ecommerce.order.domain.model;

import com.acme.ecommerce.order.domain.exception.IllegalSagaTransitionException;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Máquina de estados de la saga de un pedido. Ante cada evento determina el siguiente paso y la acción a
 * ejecutar, sin realizar operaciones de entrada/salida. Inmutable.
 * <pre>
 * RESERVING_STOCK --StockReserved--> CHARGING_PAYMENT --PaymentCompleted--> APPROVED
 *        |                                  |
 *  StockRejected                      PaymentFailed
 *        v                                  v
 *    REJECTED  <-----StockReleased---- RELEASING_STOCK  (compensación)
 * </pre>
 * Un evento puede ser:
 * <ul>
 * <li><b>Esperado</b>: avanza al siguiente paso.</li>
 * <li><b>Repetido o tardío</b>: no cambia el paso; si es un cobro tardío, se reembolsa.</li>
 * <li><b>Incompatible</b>: lanza {@code IllegalSagaTransitionException}.</li>
 * </ul>
 * La falta de respuesta se gestiona en {@link #onTimeout}.
 */
public final class OrderSaga {

    /** Reintentos de cobro antes de iniciar la compensación. */
    public static final int MAX_PAYMENT_RETRIES = 3;
    /** Intentos de liberación sin respuesta a partir de los cuales se emite una alerta. */
    public static final int RELEASE_ALARM_AFTER = 3;

    private final UUID orderId;
    private final SagaStep step;
    private final String rejectionReason;   // motivo del rechazo; null si no aplica
    private final Instant createdAt;
    private final Instant updatedAt;
    private final int timeouts;             // timeouts acumulados en el paso actual

    private OrderSaga(UUID orderId, SagaStep step, String rejectionReason, Instant createdAt, Instant updatedAt,
                      int timeouts) {
        this.orderId = Objects.requireNonNull(orderId, "orderId must not be null");
        this.step = Objects.requireNonNull(step, "step must not be null");
        this.rejectionReason = rejectionReason;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt must not be null");
        if (timeouts < 0) {
            throw new IllegalArgumentException("timeouts must not be negative");
        }
        this.timeouts = timeouts;
    }

    /** Inicia la saga: el primer paso es reservar el stock. */
    public static SagaTransition start(UUID orderId, Clock clock) {
        Objects.requireNonNull(clock, "clock must not be null");
        Instant now = clock.instant();
        return new SagaTransition(new OrderSaga(orderId, SagaStep.RESERVING_STOCK, null, now, now, 0),
                SagaAction.RESERVE_STOCK);
    }

    /** Reconstruye una saga persistida. */
    public static OrderSaga restore(UUID orderId, SagaStep step, String rejectionReason, Instant createdAt,
                                    Instant updatedAt, int timeouts) {
        return new OrderSaga(orderId, step, rejectionReason, createdAt, updatedAt, timeouts);
    }

    /** Stock reservado: se solicita el cobro. */
    public SagaTransition onStockReserved(Clock clock) {
        return switch (step) {
            case RESERVING_STOCK -> moveTo(SagaStep.CHARGING_PAYMENT, null, SagaAction.CHARGE_PAYMENT, clock);
            // Evento repetido o tardío: si ya se envió ReleaseStock, se procesa después en la misma partición.
            case CHARGING_PAYMENT, RELEASING_STOCK, APPROVED, REJECTED -> nothingToDo();
        };
    }

    /** Stock no disponible: se rechaza el pedido sin compensación. */
    public SagaTransition onStockRejected(String reason, Clock clock) {
        return switch (step) {
            case RESERVING_STOCK -> moveTo(SagaStep.REJECTED, "stock: " + reason, SagaAction.REJECT_ORDER, clock);
            // Evento repetido o posterior al timeout: no se reservó stock.
            case RELEASING_STOCK, REJECTED -> nothingToDo();
            case CHARGING_PAYMENT, APPROVED -> throw contradiction("StockRejected");
        };
    }

    /** Cobro completado: se aprueba el pedido o, si llega tras iniciar la compensación, se solicita el reembolso. */
    public SagaTransition onPaymentCompleted(Clock clock) {
        return switch (step) {
            case CHARGING_PAYMENT -> moveTo(SagaStep.APPROVED, null, SagaAction.APPROVE_ORDER, clock);
            case APPROVED -> nothingToDo();
            // Cobro tardío: el pedido continúa hacia REJECTED y se solicita el reembolso.
            case RELEASING_STOCK, REJECTED -> new SagaTransition(this, SagaAction.REFUND_PAYMENT);
            case RESERVING_STOCK -> throw contradiction("PaymentCompleted");
        };
    }

    /** Cobro rechazado: se compensa liberando el stock. */
    public SagaTransition onPaymentFailed(String reason, Clock clock) {
        return switch (step) {
            case CHARGING_PAYMENT -> moveTo(SagaStep.RELEASING_STOCK, "payment: " + reason, SagaAction.RELEASE_STOCK, clock);
            case RELEASING_STOCK, REJECTED -> nothingToDo();
            case RESERVING_STOCK, APPROVED -> throw contradiction("PaymentFailed");
        };
    }

    /** Stock liberado: finaliza la compensación y se rechaza el pedido. */
    public SagaTransition onStockReleased(Clock clock) {
        return switch (step) {
            case RELEASING_STOCK -> moveTo(SagaStep.REJECTED, rejectionReason, SagaAction.REJECT_ORDER, clock);
            case REJECTED -> nothingToDo();
            case RESERVING_STOCK, CHARGING_PAYMENT, APPROVED -> throw contradiction("StockReleased");
        };
    }

    /**
     * Gestiona la falta de respuesta. Un timeout no implica un fallo, por lo que la acción debe ser segura en ambos
     * casos; se apoya en la idempotencia de los participantes:
     * <ul>
     * <li><b>RESERVING_STOCK</b>: libera el stock.</li>
     * <li><b>CHARGING_PAYMENT</b>: reintenta el cobro hasta {@value #MAX_PAYMENT_RETRIES} veces y después compensa.</li>
     * <li><b>RELEASING_STOCK</b>: reenvía la liberación hasta obtener confirmación.</li>
     * </ul>
     */
    public SagaTransition onTimeout(Clock clock) {
        return switch (step) {
            case RESERVING_STOCK -> moveTo(SagaStep.RELEASING_STOCK, "timeout: stock", SagaAction.RELEASE_STOCK, clock);
            case CHARGING_PAYMENT -> timeouts < MAX_PAYMENT_RETRIES
                    ? stayAndRepeat(SagaAction.CHARGE_PAYMENT, clock)
                    : moveTo(SagaStep.RELEASING_STOCK, "timeout: payment", SagaAction.RELEASE_STOCK, clock);
            case RELEASING_STOCK -> stayAndRepeat(SagaAction.RELEASE_STOCK, clock);
            case APPROVED, REJECTED -> nothingToDo();
        };
    }

    /** Indica si la saga sigue abierta y sin cambios desde antes de {@code cutoff}. */
    public boolean isStuck(Instant cutoff) {
        Objects.requireNonNull(cutoff, "cutoff must not be null");
        return !isFinished() && updatedAt.isBefore(cutoff);
    }

    /** Indica si la compensación requiere intervención manual. */
    public boolean needsHumanAttention() {
        return step == SagaStep.RELEASING_STOCK && timeouts >= RELEASE_ALARM_AFTER;
    }

    /** Indica si la saga ha finalizado. */
    public boolean isFinished() {
        return step == SagaStep.APPROVED || step == SagaStep.REJECTED;
    }

    /** Avanza de paso y reinicia el contador de timeouts. */
    private SagaTransition moveTo(SagaStep next, String reason, SagaAction action, Clock clock) {
        Objects.requireNonNull(clock, "clock must not be null");
        return new SagaTransition(new OrderSaga(orderId, next, reason, createdAt, clock.instant(), 0), action);
    }

    /** Mantiene el paso actual y repite la acción, incrementando el contador de timeouts. */
    private SagaTransition stayAndRepeat(SagaAction action, Clock clock) {
        Objects.requireNonNull(clock, "clock must not be null");
        return new SagaTransition(new OrderSaga(orderId, step, rejectionReason, createdAt, clock.instant(), timeouts + 1),
                action);
    }

    private SagaTransition nothingToDo() {
        return new SagaTransition(this, SagaAction.NONE);
    }

    private IllegalSagaTransitionException contradiction(String news) {
        return new IllegalSagaTransitionException(orderId, step, news);
    }

    public UUID getOrderId() {
        return orderId;
    }

    public SagaStep getStep() {
        return step;
    }

    public Optional<String> getRejectionReason() {
        return Optional.ofNullable(rejectionReason);
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public int getTimeouts() {
        return timeouts;
    }
}
