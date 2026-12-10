package com.acme.ecommerce.order.infrastructure.scheduler;

import com.acme.ecommerce.order.application.OrderSagaOrchestrator;
import com.acme.ecommerce.order.domain.model.OrderSaga;
import com.acme.ecommerce.order.domain.model.Refund;
import com.acme.ecommerce.order.domain.port.OrderSagaRepository;
import com.acme.ecommerce.order.domain.port.RefundRepository;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/** Supervisa periódicamente las sagas y los reembolsos sin respuesta y delega su gestión en el orquestador. */
@ApplicationScoped
public class SagaWatchman {

    private static final Logger LOG = Logger.getLogger(SagaWatchman.class);

    private final OrderSagaRepository sagas;
    private final RefundRepository refunds;
    private final OrderSagaOrchestrator orchestrator;
    private final Clock clock;
    private final Duration timeout;
    private final int batchSize;

    public SagaWatchman(OrderSagaRepository sagas, RefundRepository refunds, OrderSagaOrchestrator orchestrator,
                        Clock clock,
                        @ConfigProperty(name = "order.saga.timeout") Duration timeout,
                        @ConfigProperty(name = "order.saga.watchman.batch-size") int batchSize) {
        this.sagas = sagas;
        this.refunds = refunds;
        this.orchestrator = orchestrator;
        this.clock = clock;
        this.timeout = timeout;
        this.batchSize = batchSize;
    }

    /** Si la ejecución anterior sigue en curso, se omite. */
    @Scheduled(every = "${order.saga.watchman.interval}", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    void scheduledRound() {
        patrol(clock.instant());
    }

    /**
     * Procesa los elementos detenidos, tomando {@code now} como referencia, y devuelve cuántos encontró.
     * Es público para poder simular el paso del tiempo en las pruebas.
     */
    public int patrol(Instant now) {
        Instant cutoff = now.minus(timeout);
        // Las consultas se ejecutan en transacciones cortas e independientes.
        List<UUID> stuckSagas = QuarkusTransaction.requiringNew().call(() ->
                sagas.findStuck(cutoff, batchSize).stream().map(OrderSaga::getOrderId).toList());
        List<UUID> stuckRefunds = QuarkusTransaction.requiringNew().call(() ->
                refunds.findStuck(cutoff, batchSize).stream().map(Refund::getOrderId).toList());
        // Cada elemento se procesa en su propia transacción.
        visitEach("saga", stuckSagas, orderId -> orchestrator.onTimeout(orderId, cutoff));
        visitEach("refund", stuckRefunds, orderId -> orchestrator.onRefundTimeout(orderId, cutoff));
        if (!stuckSagas.isEmpty() || !stuckRefunds.isEmpty()) {
            LOG.infof("Watchman round: %d stuck saga(s) and %d pending refund(s) older than %s",
                    stuckSagas.size(), stuckRefunds.size(), timeout);
        }
        return stuckSagas.size() + stuckRefunds.size();
    }

    /** Un error en un elemento no interrumpe el procesamiento del resto. */
    private void visitEach(String notebook, List<UUID> stuck, Consumer<UUID> visit) {
        for (UUID orderId : stuck) {
            try {
                visit.accept(orderId);
            } catch (RuntimeException e) {
                // Por ejemplo, un conflicto de bloqueo optimista: se reintentará en la siguiente ejecución.
                LOG.warnf("Watchman could not handle the %s of orderId=%s, it will look again next round: %s",
                        notebook, orderId, e.getMessage());
            }
        }
    }
}
