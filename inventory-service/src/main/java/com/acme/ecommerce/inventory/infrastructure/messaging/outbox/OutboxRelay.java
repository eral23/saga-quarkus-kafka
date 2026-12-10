package com.acme.ecommerce.inventory.infrastructure.messaging.outbox;

import com.acme.ecommerce.inventory.infrastructure.messaging.kafka.KafkaEventSender;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import java.time.Clock;
import java.util.List;

/**
 * El "cartero" de Inventario: cada poco revisa la bandeja de salida y lleva a Kafka los eventos pendientes.
 * Es el mismo que el de payment-service (copiado a propósito: cada servicio tiene el suyo).
 */
@ApplicationScoped
public class OutboxRelay {

    private static final Logger LOG = Logger.getLogger(OutboxRelay.class);

    private final OutboxEventRepository outbox;
    private final KafkaEventSender sender;
    private final Clock clock;
    private final int batchSize;

    public OutboxRelay(OutboxEventRepository outbox, KafkaEventSender sender, Clock clock,
                       @ConfigProperty(name = "inventory.outbox.relay.batch-size") int batchSize) {
        this.outbox = outbox;
        this.sender = sender;
        this.clock = clock;
        this.batchSize = batchSize;
    }

    /**
     * SKIP: si la vuelta anterior todavía no terminó (p. ej. Kafka va lento), esta se salta.
     * Toda la vuelta es UNA transacción: bloquear filas -> enviar -> marcar -> COMMIT.
     */
    @Scheduled(every = "${inventory.outbox.relay.interval}", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    @Transactional
    void publishPendingEvents() {
        List<OutboxEventEntity> pending = outbox.lockNextPending(batchSize);

        for (OutboxEventEntity event : pending) {
            try {
                sender.send(event.getEventType(), event.getMessageKey(), event.getPayload());
            } catch (RuntimeException e) {
                // Kafka no confirmó. PARAMOS aquí (no saltamos al siguiente) para no desordenar los eventos.
                // Los ya enviados en esta vuelta sí quedan marcados: el COMMIT ocurre igualmente.
                LOG.warnf("Kafka did not confirm outbox event id=%s type=%s; it will be retried. Cause: %s",
                        event.getId(), event.getEventType(), e.getMessage());
                return;
            }
            event.markPublished(clock.instant());   // dirty checking: el UPDATE se hace en el COMMIT
            LOG.infof("Outbox event published id=%s type=%s key=%s",
                    event.getId(), event.getEventType(), event.getMessageKey());
        }
    }
}
