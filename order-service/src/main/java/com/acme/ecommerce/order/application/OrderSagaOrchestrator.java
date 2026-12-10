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
 * Orquestador de la saga de pedidos: ante cada evento carga el estado de la saga, delega la decisión en el
 * dominio ({@link OrderSaga}) y ejecuta la acción resultante.
 * <p>
 * El nuevo estado, el comando en el Outbox y el cambio del pedido se guardan en una única transacción.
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

    /** Inicia la saga de un pedido nuevo solicitando la reserva de stock. */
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

    /** El {@code paymentId} se necesita para solicitar el reembolso si el cobro llega fuera de plazo. */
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
     * Gestiona una saga detenida desde antes de {@code cutoff}. Cada saga se procesa en su propia transacción.
     * <p>
     * El estado se vuelve a comprobar tras la lectura, porque la respuesta pudo llegar después de la consulta. Si
     * ambas transacciones coinciden, el bloqueo optimista hace fallar una de ellas, que se reintenta más tarde.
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

    /** Registra la confirmación de un reembolso. Falla si el reembolso no fue solicitado. */
    @Transactional
    public void onPaymentRefunded(UUID orderId, UUID paymentId) {
        Refund refund = refunds.findByOrderId(orderId).orElseThrow(() -> new RefundNotFoundException(orderId));
        Refund done = refund.markDone(paymentId, clock);

        if (done.getStatus() == refund.getStatus()) {
            LOG.infof("Refund already %s, PaymentRefunded is repeated: nothing to do orderId=%s", refund.getStatus(), orderId);
            return;
        }
        refunds.save(done);
        LOG.infof("Refund %s -> %s: Pagos gave the money back paymentId=%s orderId=%s",
                refund.getStatus(), done.getStatus(), paymentId, orderId);
    }

    /**
     * Reenvía un reembolso sin confirmar. Una compensación no se abandona: tras varios intentos se emite una alerta.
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

    /** Variante para eventos que no incluyen {@code paymentId}. */
    private void react(UUID orderId, String news, Function<OrderSaga, SagaTransition> reaction) {
        react(orderId, news, reaction, null);
    }

    /** Carga la saga, aplica el evento y ejecuta la acción resultante. */
    private void react(UUID orderId, String news, Function<OrderSaga, SagaTransition> reaction, UUID paymentId) {
        OrderSaga saga = sagas.findByOrderId(orderId).orElseThrow(() -> new SagaNotFoundException(orderId));
        SagaTransition transition = reaction.apply(saga);

        if (!transition.hasAction()) {
            LOG.infof("Saga already in %s, %s is repeated: nothing to do orderId=%s", saga.getStep(), news, orderId);
            return;
        }
        sagas.save(transition.saga());
        execute(transition, orderId, paymentId);
        LOG.infof("Saga %s -> %s after %s, action %s orderId=%s",
                saga.getStep(), transition.saga().getStep(), news, transition.action(), orderId);
    }

    /** Variante para acciones que no requieren {@code paymentId}. */
    private void execute(SagaTransition transition, UUID orderId) {
        execute(transition, orderId, null);
    }

    /**
     * Ejecuta la acción decidida por el dominio. El switch es exhaustivo: una acción nueva obliga a definir su caso.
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

    /** Solicita el reembolso de un cobro tardío. Se admite un único reembolso por pedido. */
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

    /** Aplica una transición de estado al pedido y lo guarda solo si ha cambiado. */
    private void finishOrder(UUID orderId, UnaryOperator<Order> transition) {
        Order current = loadOrder(orderId);
        Order finished = transition.apply(current);
        if (finished.getStatus() != current.getStatus()) {
            orders.save(finished);
            LOG.infof("Order %s -> %s orderId=%s", current.getStatus(), finished.getStatus(), orderId);
        }
    }

    private Order loadOrder(UUID orderId) {
        return orders.findById(orderId).orElseThrow(() -> new OrderNotFoundException(orderId));
    }
}
