package com.acme.ecommerce.order.domain.model;

import com.acme.ecommerce.order.domain.exception.IllegalSagaTransitionException;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * La saga de UN pedido: la PARTITURA del director de orquesta. Recuerda en qué paso va y, ante cada noticia,
 * decide el paso siguiente y qué hay que HACER (SagaTransition). No envía nada ni guarda nada: solo decide.
 *
 * <pre>
 *  RESERVING_STOCK --StockReserved--> CHARGING_PAYMENT --PaymentCompleted--> APPROVED   (fin feliz)
 *        |                                   |
 *   StockRejected                       PaymentFailed
 *        v                                   v
 *     REJECTED  <------StockReleased------ RELEASING_STOCK (compensación: devolver el stock)
 * </pre>
 *
 * Ante cada noticia hay TRES respuestas posibles (la misma regla que en Order, bloque 5):
 * <ul>
 *   <li><b>Esperada</b>: avanza de paso y dice qué hacer.</li>
 *   <li><b>Repetida o tardía</b> (Kafka la entregó otra vez, el participante repitió su respuesta, o llegó
 *       después de un timeout): NONE, no cambia nada.</li>
 *   <li><b>Contradictoria</b> (imposible en este paso): IllegalSagaTransitionException -> DLQ.</li>
 * </ul>
 * Y una "noticia" más, que no llega por Kafka sino del SERENO (bloque 7): {@link #onTimeout} = "no sé qué pasó".
 * <p>
 * Cada método es un switch EXPRESIÓN sobre el paso: exhaustivo, así que si mañana añades un paso nuevo,
 * no compila hasta que decidas qué hace ese paso con CADA noticia. Inmutable, como Order.
 */
public final class OrderSaga {

    /** Cobrando: cuántas veces pregunta otra vez a Pagos antes de rendirse (rendirse es caro: reembolsos). */
    public static final int MAX_PAYMENT_RETRIES = 3;
    /** Devolviendo: a partir de cuántas visitas del sereno sin respuesta hay que avisar a un humano. */
    public static final int RELEASE_ALARM_AFTER = 3;

    private final UUID orderId;
    private final SagaStep step;
    private final String rejectionReason;   // por qué terminó (o va a terminar) rechazado; null si no
    private final Instant createdAt;
    private final Instant updatedAt;        // la última vez que la página "se movió" (o la visitó el sereno)
    private final int timeouts;             // visitas del sereno EN ESTE PASO (al cambiar de paso vuelve a 0)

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

    /** Arranca la saga de un pedido recién creado: el primer paso es reservar el stock. */
    public static SagaTransition start(UUID orderId, Clock clock) {
        Objects.requireNonNull(clock, "clock must not be null");
        Instant now = clock.instant();
        return new SagaTransition(new OrderSaga(orderId, SagaStep.RESERVING_STOCK, null, now, now, 0),
                SagaAction.RESERVE_STOCK);
    }

    /** Reconstruye una saga guardada (desde la base de datos). No aplica reglas. */
    public static OrderSaga restore(UUID orderId, SagaStep step, String rejectionReason, Instant createdAt,
                                    Instant updatedAt, int timeouts) {
        return new OrderSaga(orderId, step, rejectionReason, createdAt, updatedAt, timeouts);
    }

    /** Inventario apartó el stock: ahora toca cobrar (el pivote, al final). */
    public SagaTransition onStockReserved(Clock clock) {
        return switch (step) {
            case RESERVING_STOCK -> moveTo(SagaStep.CHARGING_PAYMENT, null, SagaAction.CHARGE_PAYMENT, clock);
            // Repetida. O TARDÍA en RELEASING_STOCK (el sereno se rindió antes): el ReleaseStock que ya enviamos
            // va DETRÁS en la misma partición, así que ese stock se devolverá. Nada que hacer.
            case CHARGING_PAYMENT, RELEASING_STOCK, APPROVED, REJECTED -> nothingToDo();
        };
    }

    /** Inventario no pudo reservar (todo o nada): no hay nada que compensar, el pedido se rechaza. */
    public SagaTransition onStockRejected(String reason, Clock clock) {
        return switch (step) {
            case RESERVING_STOCK -> moveTo(SagaStep.REJECTED, "stock: " + reason, SagaAction.REJECT_ORDER, clock);
            // Repetida. O TARDÍA (bloque 7c): el sereno se cansó de esperar y ya pidió devolver el stock; luego llegó
            // este "no había stock". Inofensivo: no se apartó nada. Antes del sereno esto era imposible.
            case RELEASING_STOCK, REJECTED -> nothingToDo();
            // Inventario ya había dicho "reservado": decide UNA vez por pedido, así que esto es imposible.
            case CHARGING_PAYMENT, APPROVED -> throw contradiction("StockRejected");
        };
    }

    /** Pagos cobró: fin feliz... o, si llega TARDE, un reembolso (bloque 7d). */
    public SagaTransition onPaymentCompleted(Clock clock) {
        return switch (step) {
            case CHARGING_PAYMENT -> moveTo(SagaStep.APPROVED, null, SagaAction.APPROVE_ORDER, clock);
            case APPROVED -> nothingToDo();   // repetida
            // TARDÍA (bloque 7d): el sereno se rindió, el pedido se está rechazando (o ya lo está)... y Pagos SÍ cobró.
            // El dinero del cliente tiene que volver: REEMBOLSO. La página NO cambia (ni paso, ni visitas, ni hora):
            // el pedido sigue su camino hacia REJECTED; el reembolso se apunta en OTRO libro (order_refunds).
            case RELEASING_STOCK, REJECTED -> new SagaTransition(this, SagaAction.REFUND_PAYMENT);
            // Aún reservando: NUNCA pedimos cobrar. Dinero cobrado sin pedirlo -> alarma.
            case RESERVING_STOCK -> throw contradiction("PaymentCompleted");
        };
    }

    /** Pagos no pudo cobrar: hay que COMPENSAR lo que sí se hizo (devolver el stock), en orden inverso. */
    public SagaTransition onPaymentFailed(String reason, Clock clock) {
        return switch (step) {
            case CHARGING_PAYMENT -> moveTo(SagaStep.RELEASING_STOCK, "payment: " + reason, SagaAction.RELEASE_STOCK, clock);
            case RELEASING_STOCK, REJECTED -> nothingToDo();   // repetida, o tardía (el sereno ya se había rendido)
            case RESERVING_STOCK, APPROVED -> throw contradiction("PaymentFailed");
        };
    }

    /** Inventario devolvió el stock: termina la compensación, el pedido se rechaza. */
    public SagaTransition onStockReleased(Clock clock) {
        return switch (step) {
            case RELEASING_STOCK -> moveTo(SagaStep.REJECTED, rejectionReason, SagaAction.REJECT_ORDER, clock);
            case REJECTED -> nothingToDo();   // repetida
            // Nunca pedimos liberar en estos pasos: alguien devolvió stock de un pedido vivo (o aprobado).
            case RESERVING_STOCK, CHARGING_PAYMENT, APPROVED -> throw contradiction("StockReleased");
        };
    }

    /**
     * El SERENO encontró esta página parada demasiado tiempo (bloque 7). Un timeout NO significa "falló":
     * significa "NO SÉ qué pasó". Por eso la respuesta es siempre una acción SEGURA EN LOS DOS MUNDOS
     * (tanto si el participante hizo su trabajo como si no), gracias a que Inventario y Pagos son idempotentes:
     * <ul>
     *   <li><b>Reservando</b>: "devuelve" (si apartó, lo devuelve; si no, deja una lápida). Rendirse aquí es barato.</li>
     *   <li><b>Cobrando</b>: rendirse es CARO (si sí cobró, habrá que reembolsar), así que primero PREGUNTA OTRA VEZ
     *       (Pagos cobra una sola vez por pedido y repite su respuesta). Tras {@value #MAX_PAYMENT_RETRIES}
     *       preguntas sin respuesta, se rinde: devuelve el stock.</li>
     *   <li><b>Devolviendo</b>: una compensación NUNCA se abandona: reenvía "devuelve" (devolver dos veces no hace
     *       nada). A partir de {@value #RELEASE_ALARM_AFTER} visitas, {@link #needsHumanAttention()}.</li>
     * </ul>
     */
    public SagaTransition onTimeout(Clock clock) {
        return switch (step) {
            case RESERVING_STOCK -> moveTo(SagaStep.RELEASING_STOCK, "timeout: stock", SagaAction.RELEASE_STOCK, clock);
            case CHARGING_PAYMENT -> timeouts < MAX_PAYMENT_RETRIES
                    ? stayAndRepeat(SagaAction.CHARGE_PAYMENT, clock)
                    : moveTo(SagaStep.RELEASING_STOCK, "timeout: payment", SagaAction.RELEASE_STOCK, clock);
            case RELEASING_STOCK -> stayAndRepeat(SagaAction.RELEASE_STOCK, clock);
            case APPROVED, REJECTED -> nothingToDo();   // terminada mientras el sereno caminaba: nada que hacer
        };
    }

    /** ¿Está abierta y sin moverse desde antes de {@code cutoff}? (lo que busca el sereno) */
    public boolean isStuck(Instant cutoff) {
        Objects.requireNonNull(cutoff, "cutoff must not be null");
        return !isFinished() && updatedAt.isBefore(cutoff);
    }

    /** La compensación no se confirma por más que se repita: algo está roto de verdad, que lo mire una persona. */
    public boolean needsHumanAttention() {
        return step == SagaStep.RELEASING_STOCK && timeouts >= RELEASE_ALARM_AFTER;
    }

    /** ¿La saga ya terminó (bien o mal)? */
    public boolean isFinished() {
        return step == SagaStep.APPROVED || step == SagaStep.REJECTED;
    }

    /** Cambia de paso: la página "se mueve" y las visitas del sereno vuelven a 0. */
    private SagaTransition moveTo(SagaStep next, String reason, SagaAction action, Clock clock) {
        Objects.requireNonNull(clock, "clock must not be null");
        return new SagaTransition(new OrderSaga(orderId, next, reason, createdAt, clock.instant(), 0), action);
    }

    /** Se queda en el mismo paso y REPITE la orden: el sereno apunta su visita (+1) y la hora (no volverá hasta X). */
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
