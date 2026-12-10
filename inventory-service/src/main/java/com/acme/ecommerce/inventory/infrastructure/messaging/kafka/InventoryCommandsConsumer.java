package com.acme.ecommerce.inventory.infrastructure.messaging.kafka;

import com.acme.ecommerce.inventory.commands.ReleaseStock;
import com.acme.ecommerce.inventory.commands.ReserveStock;
import com.acme.ecommerce.inventory.domain.exception.InvalidReservationException;
import io.smallrye.faulttolerance.api.ExponentialBackoff;
import io.smallrye.reactive.messaging.annotations.Blocking;
import jakarta.enterprise.context.ApplicationScoped;
import org.apache.avro.specific.SpecificRecord;
import org.eclipse.microprofile.faulttolerance.Retry;
import org.eclipse.microprofile.reactive.messaging.Incoming;
import org.jboss.logging.Logger;

/**
 * Adaptador de ENTRADA (Hexagonal): escucha el topic inventory-commands, donde llegan DOS tipos de comando.
 *
 * Qué pasa cuando algo falla:
 * - TRANSITORIO (la base de datos no responde, o OptimisticLockException porque otro pedido se llevó
 *   la misma unidad a la vez): @Retry lo reintenta. Cada intento abre una transacción NUEVA en el handler,
 *   así que VUELVE A LEER el estante fresco y el dominio decide otra vez.
 * - PERMANENTE (datos imposibles, o un mensaje que no es un comando): abortOn = no se reintenta.
 * - Si al final sigue fallando, la failure-strategy del canal (dead-letter-queue) lo copia a la DLQ y SIGUE.
 */
@ApplicationScoped
public class InventoryCommandsConsumer {

    private static final Logger LOG = Logger.getLogger(InventoryCommandsConsumer.class);

    private final InventoryCommandsHandler handler;

    public InventoryCommandsConsumer(InventoryCommandsHandler handler) {
        this.handler = handler;
    }

    /**
     * El parámetro es SpecificRecord (la "madre" de todas las clases generadas por Avro): en este topic
     * puede llegar un ReserveStock o un ReleaseStock. El deserializador mira qué esquema usó quien escribió
     * el mensaje y crea la clase que toca; el switch con patrones (Java 21) reparte cada tipo a su método.
     * - SIN @Transactional aquí: la transacción la abre el handler, una nueva en CADA intento.
     */
    @Incoming("inventory-commands-in")
    @Blocking
    @Retry(maxRetries = 3, delay = 500, abortOn = {InvalidReservationException.class, UnsupportedCommandException.class})
    @ExponentialBackoff
    public void onCommand(SpecificRecord command) {
        switch (command) {
            case ReserveStock reserve -> {
                LOG.debugf("Processing ReserveStock commandId=%s orderId=%s", reserve.getCommandId(), reserve.getOrderId());
                handler.handle(reserve);
            }
            case ReleaseStock release -> {
                LOG.debugf("Processing ReleaseStock commandId=%s orderId=%s", release.getCommandId(), release.getOrderId());
                handler.handle(release);
            }
            // SpecificRecord no es "sealed" (cualquiera puede crear más tipos), así que el default es obligatorio.
            default -> throw new UnsupportedCommandException(
                    "inventory-commands does not accept " + command.getSchema().getFullName());
        }
    }
}
