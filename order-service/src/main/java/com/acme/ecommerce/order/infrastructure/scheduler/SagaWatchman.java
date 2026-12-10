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

/**
 * El SERENO (bloque 7): cada poco hojea la libreta de Ana buscando páginas ABIERTAS que llevan demasiado
 * tiempo sin moverse (una respuesta que no llega: la orden acabó en la DLQ de un participante, un servicio
 * caído durante días...) y le pasa cada una a Ana (OrderSagaOrchestrator.onTimeout), que decide con la regla
 * "timeout = NO SÉ -> acción segura en los dos mundos".
 * <p>
 * Es un ADAPTADOR DE ENTRADA, como un consumidor de Kafka o un endpoint REST: solo que lo despierta el RELOJ.
 * <p>
 * Bloque 7d: en cada ronda hojea DOS libretas con las mismas reglas: la de sagas (order_sagas) y el libro de
 * devoluciones (order_refunds, los reembolsos PENDING que Pagos aún no ha confirmado).
 */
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

    /** SKIP: si la ronda anterior aún no terminó, esta se salta (nunca dos serenos a la vez en esta instancia). */
    @Scheduled(every = "${order.saga.watchman.interval}", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    void scheduledRound() {
        patrol(clock.instant());
    }

    /**
     * Una ronda, como si ahora fuera {@code now}. Pública para los tests: así simulan "han pasado 16 minutos"
     * sin esperarlos. Devuelve cuántas páginas paradas encontró, sumando las dos libretas.
     */
    public int patrol(Instant now) {
        Instant cutoff = now.minus(timeout);
        // 1) Las DOS listas (solo nombres), cada una en una transacción corta de solo lectura.
        List<UUID> stuckSagas = QuarkusTransaction.requiringNew().call(() ->
                sagas.findStuck(cutoff, batchSize).stream().map(OrderSaga::getOrderId).toList());
        List<UUID> stuckRefunds = QuarkusTransaction.requiringNew().call(() ->
                refunds.findStuck(cutoff, batchSize).stream().map(Refund::getOrderId).toList());
        // 2) Cada página en SU transacción (dentro de Ana): si una falla, las demás siguen.
        visitEach("saga", stuckSagas, orderId -> orchestrator.onTimeout(orderId, cutoff));
        visitEach("refund", stuckRefunds, orderId -> orchestrator.onRefundTimeout(orderId, cutoff));
        if (!stuckSagas.isEmpty() || !stuckRefunds.isEmpty()) {
            LOG.infof("Watchman round: %d stuck saga(s) and %d pending refund(s) older than %s",
                    stuckSagas.size(), stuckRefunds.size(), timeout);
        }
        return stuckSagas.size() + stuckRefunds.size();
    }

    /** El mismo bucle para las dos libretas: una visita rota no para la ronda (la página envenenada). */
    private void visitEach(String notebook, List<UUID> stuck, Consumer<UUID> visit) {
        for (UUID orderId : stuck) {
            try {
                visit.accept(orderId);
            } catch (RuntimeException e) {
                // P. ej. la respuesta llegó justo a la vez (@Version): nada se guardó, la próxima ronda lo verá.
                LOG.warnf("Watchman could not handle the %s of orderId=%s, it will look again next round: %s",
                        notebook, orderId, e.getMessage());
            }
        }
    }
}
