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
 * Adaptador de ENTRADA (Hexagonal): las respuestas de Inventario al director de orquesta.
 * En inventory-events llegan TRES tipos (StockReserved, StockRejected, StockReleased) en el MISMO topic
 * (así las de un mismo pedido llegan en orden): recibimos SpecificRecord y repartimos con un switch.
 *
 * Qué pasa cuando algo falla:
 * - PASAJERO (la BD no responde, OptimisticLockException en la saga): @Retry, transacción NUEVA, relee la saga.
 * - PERMANENTE (abortOn): saga o pedido inexistentes, noticia contradictoria (🚨), o un mensaje que no es
 *   una respuesta de Inventario. Reintentar no lo arregla: directo a la DLQ (inventory-events-order-dlq).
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
            // SpecificRecord no es "sealed", así que el default es obligatorio.
            default -> throw new UnsupportedMessageException(
                    "inventory-events does not accept " + event.getSchema().getFullName());
        }
    }
}
