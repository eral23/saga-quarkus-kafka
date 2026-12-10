package com.acme.ecommerce.inventory.infrastructure.messaging.outbox;

import com.acme.ecommerce.inventory.infrastructure.messaging.kafka.KafkaEventSender;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import java.time.Clock;
import java.util.List;

/** Publica periódicamente en Kafka los mensajes pendientes del Outbox. */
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

    /** Cada ejecución es una única transacción; si la anterior sigue en curso, se omite. */
    @Scheduled(every = "${inventory.outbox.relay.interval}", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    @Transactional
    void publishPendingEvents() {
        List<OutboxEventEntity> pending = outbox.lockNextPending(batchSize);

        for (OutboxEventEntity event : pending) {
            try {
                sender.send(event.getEventType(), event.getMessageKey(), event.getPayload());
            } catch (RuntimeException e) {
                // Se detiene el envío para conservar el orden; los mensajes ya enviados quedan marcados como publicados.
                LOG.warnf("Kafka did not confirm outbox event id=%s type=%s; it will be retried. Cause: %s",
                        event.getId(), event.getEventType(), e.getMessage());
                return;
            }
            event.markPublished(clock.instant());
            LOG.infof("Outbox event published id=%s type=%s key=%s",
                    event.getId(), event.getEventType(), event.getMessageKey());
        }
    }
}
