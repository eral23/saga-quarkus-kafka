package com.acme.ecommerce.order.application;

import com.acme.ecommerce.order.domain.exception.OrderNotFoundException;
import com.acme.ecommerce.order.domain.exception.RefundNotFoundException;
import com.acme.ecommerce.order.domain.exception.SagaNotFoundException;
import com.acme.ecommerce.order.domain.model.Order;
import com.acme.ecommerce.order.domain.model.OrderSaga;
import com.acme.ecommerce.order.domain.model.Refund;
import com.acme.ecommerce.order.domain.model.SagaTransition;
import com.acme.ecommerce.order.domain.port.OrderRepository;
import com.acme.ecommerce.order.domain.port.OrderSagaRepository;
import com.acme.ecommerce.order.domain.port.RefundRepository;
import com.acme.ecommerce.order.domain.port.SagaCommandPublisher;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import org.jboss.logging.Logger;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * El DIRECTOR DE ORQUESTA (Ana): ante cada noticia, abre la libreta (order_sagas), deja que la partitura
 * (OrderSaga, el dominio) decida, y EJECUTA la acción: enviar un comando o terminar el pedido.
 *
 * Todo ocurre en UNA transacción (la del handler que recibió la noticia, o la de createOrder):
 * el nuevo paso de la saga, el comando en el Outbox y el cambio del pedido se guardan JUNTOS, o ninguno.
 * <p>
 * Bloque 7d: Ana tiene DOS libretas. La de sagas (order_sagas) y el LIBRO DE DEVOLUCIONES (order_refunds),
 * donde apunta los reembolsos que pidió a Pagos por un cobro que llegó tarde.
 */
@ApplicationScoped
public class OrderSagaOrchestrator {

    private static final Logger LOG = Logger.getLogger(OrderSagaOrchestrator.class);

    private final OrderSagaRepository sagas;
    private final RefundRepository refunds;
    private final OrderRepository orders;
    private final SagaCommandPublisher commands;
    private final Clock clock;

    public OrderSagaOrchestrator(OrderSagaRepository sagas, RefundRepository refunds, OrderRepository orders,
                                 SagaCommandPublisher commands, Clock clock) {
        this.sagas = sagas;
        this.refunds = refunds;
        this.orders = orders;
        this.commands = commands;
        this.clock = clock;
    }

    /** Un pedido nuevo: Ana abre una página en la libreta y pide a Inventario que aparte el stock. */
    @Transactional
    public void start(Order order) {
        Objects.requireNonNull(order, "order must not be null");
        SagaTransition started = OrderSaga.start(order.getId(), clock);
        sagas.save(started.saga());
        execute(started, order.getId());
        LOG.infof("Saga started in %s orderId=%s", started.saga().getStep(), order.getId());
    }

    @Transactional
    public void onStockReserved(UUID orderId) {
        react(orderId, "StockReserved", saga -> saga.onStockReserved(clock));
    }

    @Transactional
    public void onStockRejected(UUID orderId, String reason) {
        react(orderId, "StockRejected", saga -> saga.onStockRejected(reason, clock));
    }

    @Transactional
    public void onStockReleased(UUID orderId) {
        react(orderId, "StockReleased", saga -> saga.onStockReleased(clock));
    }

    /**
     * Pagos cobró. Es la ÚNICA noticia que trae el número del cobro (paymentId): Ana lo necesita si el cobro llegó
     * TARDE (bloque 7d), para pedir que devuelvan ESE cobro.
     */
    @Transactional
    public void onPaymentCompleted(UUID orderId, UUID paymentId) {
        Objects.requireNonNull(paymentId, "paymentId must not be null");
        react(orderId, "PaymentCompleted", saga -> saga.onPaymentCompleted(clock), paymentId);
    }

    @Transactional
    public void onPaymentFailed(UUID orderId, String reason) {
        react(orderId, "PaymentFailed", saga -> saga.onPaymentFailed(reason, clock));
    }

    /**
     * El SERENO (bloque 7) encontró la página de este pedido parada desde antes de {@code cutoff}.
     * En SU PROPIA transacción (una por saga): si falla una, las demás siguen.
     * <p>
     * Primero se RE-COMPRUEBA con la página recién leída: entre que el sereno hizo su lista y llega a esta página,
     * puede haber llegado la respuesta. Y si llega JUSTO ahora, en otro hilo, los dos COMMIT chocan (@Version):
     * uno falla, no se guarda nada de él, y la siguiente ronda (o el @Retry del consumidor) relee y decide de nuevo.
     */
    @Transactional
    public void onTimeout(UUID orderId, Instant cutoff) {
        OrderSaga saga = sagas.findByOrderId(orderId).orElseThrow(() -> new SagaNotFoundException(orderId));
        if (!saga.isStuck(cutoff)) {
            LOG.infof("Saga in %s moved while the watchman was walking: nothing to do orderId=%s", saga.getStep(), orderId);
            return;
        }
        SagaTransition transition = saga.onTimeout(clock);
        if (!transition.hasAction()) {
            return;
        }
        sagas.save(transition.saga());
        execute(transition, orderId);
        LOG.warnf("Saga TIMEOUT in %s (visit %d): %s -> %s, action %s orderId=%s", saga.getStep(),
                saga.getTimeouts() + 1, saga.getStep(), transition.saga().getStep(), transition.action(), orderId);
        if (transition.saga().needsHumanAttention()) {
            LOG.errorf("ALARM: the stock release is still unconfirmed after %d watchman visits. Check inventory-service "
                    + "(and its DLQ) orderId=%s", transition.saga().getTimeouts(), orderId);
        }
    }

    /**
     * Bloque 7d: Pagos confirmó que DEVOLVIÓ el dinero. Abrir el libro de devoluciones -> la página decide -> guardar.
     * Sin página = nunca pedimos ese reembolso (RefundNotFoundException -> DLQ).
     */
    @Transactional
    public void onPaymentRefunded(UUID orderId, UUID paymentId) {
        Refund refund = refunds.findByOrderId(orderId).orElseThrow(() -> new RefundNotFoundException(orderId));
        Refund done = refund.markDone(paymentId, clock);   // aquí puede saltar IllegalRefundStateException (otro cobro)

        if (done.getStatus() == refund.getStatus()) {
            LOG.infof("Refund already %s, PaymentRefunded is repeated: nothing to do orderId=%s", refund.getStatus(), orderId);
            return;
        }
        refunds.save(done);
        LOG.infof("Refund %s -> %s: Pagos gave the money back paymentId=%s orderId=%s",
                refund.getStatus(), done.getStatus(), paymentId, orderId);
    }

    /**
     * El SERENO encontró una página del LIBRO DE DEVOLUCIONES parada (bloque 7d). Misma forma que onTimeout:
     * releer y re-comprobar (la lista es una foto), la página decide (+1 visita), Ana guarda y REENVÍA RefundPayment.
     * Una compensación nunca se abandona: no hay "rendirse", solo la ALARMA a partir de 3 visitas.
     */
    @Transactional
    public void onRefundTimeout(UUID orderId, Instant cutoff) {
        Refund refund = refunds.findByOrderId(orderId).orElseThrow(() -> new RefundNotFoundException(orderId));
        if (!refund.isStuck(cutoff)) {
            LOG.infof("Refund %s moved while the watchman was walking: nothing to do orderId=%s", refund.getStatus(), orderId);
            return;
        }
        Refund visited = refund.onTimeout(clock);
        refunds.save(visited);
        commands.sendRefundPayment(visited);
        LOG.warnf("Refund TIMEOUT (visit %d): asking Pagos again to refund paymentId=%s orderId=%s",
                visited.getTimeouts(), visited.getPaymentId(), orderId);
        if (visited.needsHumanAttention()) {
            LOG.errorf("ALARM: the refund is still unconfirmed after %d watchman visits. Check payment-service "
                    + "(and its DLQ) orderId=%s", visited.getTimeouts(), orderId);
        }
    }

    /** Las noticias que NO traen paymentId (todas menos PaymentCompleted). */
    private void react(UUID orderId, String news, Function<OrderSaga, SagaTransition> reaction) {
        react(orderId, news, reaction, null);
    }

    /** Abrir la libreta -> la partitura decide -> (si hay algo que hacer) apuntar el paso nuevo y hacerlo. */
    private void react(UUID orderId, String news, Function<OrderSaga, SagaTransition> reaction, UUID paymentId) {
        OrderSaga saga = sagas.findByOrderId(orderId).orElseThrow(() -> new SagaNotFoundException(orderId));
        SagaTransition transition = reaction.apply(saga);   // aquí puede saltar IllegalSagaTransitionException (alarma)

        if (!transition.hasAction()) {
            LOG.infof("Saga already in %s, %s is repeated: nothing to do orderId=%s", saga.getStep(), news, orderId);
            return;
        }
        sagas.save(transition.saga());
        execute(transition, orderId, paymentId);
        LOG.infof("Saga %s -> %s after %s, action %s orderId=%s",
                saga.getStep(), transition.saga().getStep(), news, transition.action(), orderId);
    }

    /** start y onTimeout: sus acciones nunca son REFUND_PAYMENT, así que no necesitan paymentId. */
    private void execute(SagaTransition transition, UUID orderId) {
        execute(transition, orderId, null);
    }

    /**
     * Ejecuta la acción que decidió la partitura. Switch EXPRESIÓN (devuelve "qué hacer"): exhaustivo,
     * así que si mañana añades una acción nueva, no compila hasta que digas cómo se ejecuta.
     * (Eso pasó en el bloque 7d: al añadir REFUND_PAYMENT, este switch dejó de compilar hasta tener su caso.)
     */
    private void execute(SagaTransition transition, UUID orderId, UUID paymentId) {
        Runnable action = switch (transition.action()) {
            case RESERVE_STOCK -> () -> commands.sendReserveStock(loadOrder(orderId));
            case CHARGE_PAYMENT -> () -> commands.sendChargePayment(loadOrder(orderId));
            case RELEASE_STOCK -> () -> commands.sendReleaseStock(orderId);
            case APPROVE_ORDER -> () -> finishOrder(orderId, order -> order.approve(clock));
            case REJECT_ORDER -> () -> finishOrder(orderId, order -> order.reject(clock));
            case REFUND_PAYMENT -> () -> askForRefund(orderId, paymentId, transition.saga());
            case NONE -> () -> { };
        };
        action.run();
    }

    /**
     * Bloque 7d: un cobro TARDÍO. Si el libro de devoluciones aún no tiene página para este pedido, la abre (PENDING)
     * y deja "devuelve" en la bandeja de salida, en la MISMA transacción. Si ya la tiene (llegó otro PaymentCompleted
     * del mismo cobro), nada: un pedido, un reembolso. Si Pagos no contesta, ya insistirá el sereno.
     */
    private void askForRefund(UUID orderId, UUID paymentId, OrderSaga saga) {
        if (refunds.findByOrderId(orderId).isPresent()) {
            LOG.infof("Refund already requested, the late PaymentCompleted is repeated: nothing to do orderId=%s", orderId);
            return;
        }
        String reason = "late PaymentCompleted after " + saga.getRejectionReason().orElse(saga.getStep().name());
        Refund refund = Refund.open(orderId, paymentId, reason, clock);
        refunds.save(refund);
        commands.sendRefundPayment(refund);
        LOG.warnf("Late payment: asking Pagos to refund paymentId=%s (%s) orderId=%s", paymentId, reason, orderId);
    }

    /** Lee -> el dominio (Order) decide -> guarda. Order.approve/reject son idempotentes (bloque 5a). */
    private void finishOrder(UUID orderId, UnaryOperator<Order> transition) {
        Order current = loadOrder(orderId);
        Order finished = transition.apply(current);   // ¡recoger el resultado! Order es inmutable
        if (finished.getStatus() != current.getStatus()) {
            orders.save(finished);
            LOG.infof("Order %s -> %s orderId=%s", current.getStatus(), finished.getStatus(), orderId);
        }
    }

    private Order loadOrder(UUID orderId) {
        return orders.findById(orderId).orElseThrow(() -> new OrderNotFoundException(orderId));
    }
}
