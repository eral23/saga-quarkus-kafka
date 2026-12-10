package com.acme.ecommerce.order.infrastructure.messaging.kafka;

import com.acme.ecommerce.inventory.events.StockRejected;
import com.acme.ecommerce.inventory.events.StockReleased;
import com.acme.ecommerce.inventory.events.StockReserved;
import com.acme.ecommerce.order.domain.exception.IllegalOrderStateException;
import com.acme.ecommerce.order.domain.exception.IllegalSagaTransitionException;
import com.acme.ecommerce.order.domain.exception.OrderNotFoundException;
import com.acme.ecommerce.order.domain.exception.SagaNotFoundException;
import io.smallrye.faulttolerance.api.ExponentialBackoff;
import io.smallrye.reactive.messaging.annotations.Blocking;
import jakarta.enterprise.context.ApplicationScoped;
import org.apache.avro.specific.SpecificRecord;
import org.eclipse.microprofile.faulttolerance.Retry;
import org.eclipse.microprofile.reactive.messaging.Incoming;

/**
 * Consumidor de las respuestas de inventory-service. Los tres tipos de evento comparten topic para conservar el
 * orden por pedido.
 * <ul>
 * <li>Errores transitorios: se reintentan con backoff exponencial.</li>
 * <li>Errores permanentes: se envían directamente a la DLQ.</li>
 * </ul>
 */
@ApplicationScoped
public class InventoryEventsConsumer {

    private final InventoryEventsHandler handler;

    public InventoryEventsConsumer(InventoryEventsHandler handler) {
        this.handler = handler;
    }

    @Incoming("inventory-events-in")
    @Blocking
    @Retry(maxRetries = 3, delay = 500, abortOn = {SagaNotFoundException.class, IllegalSagaTransitionException.class,
            OrderNotFoundException.class, IllegalOrderStateException.class, UnsupportedMessageException.class})
    @ExponentialBackoff
    public void onEvent(SpecificRecord event) {
        switch (event) {
            case StockReserved reserved -> handler.handle(reserved);
            case StockRejected rejected -> handler.handle(rejected);
            case StockReleased released -> handler.handle(released);
            default -> throw new UnsupportedMessageException(
                    "inventory-events does not accept " + event.getSchema().getFullName());
        }
    }
}
