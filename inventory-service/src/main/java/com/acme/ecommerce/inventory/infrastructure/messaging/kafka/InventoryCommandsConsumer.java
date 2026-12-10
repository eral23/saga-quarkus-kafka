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
 * Consumidor de los comandos de inventario enviados por el orquestador.
 * <ul>
 * <li>Errores transitorios: se reintentan con backoff exponencial.</li>
 * <li>Errores permanentes: se envían directamente a la DLQ.</li>
 * </ul>
 */
@ApplicationScoped
public class InventoryCommandsConsumer {

    private static final Logger LOG = Logger.getLogger(InventoryCommandsConsumer.class);

    private final InventoryCommandsHandler handler;

    public InventoryCommandsConsumer(InventoryCommandsHandler handler) {
        this.handler = handler;
    }

    /**
     * Recibe SpecificRecord porque el topic admite varios tipos de comando.
     * La transacción se abre en el handler, una por cada intento.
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
            default -> throw new UnsupportedCommandException(
                    "inventory-commands does not accept " + command.getSchema().getFullName());
        }
    }
}
