package com.acme.ecommerce.order.infrastructure.messaging.kafka;

import com.acme.ecommerce.order.application.OrderSagaOrchestrator;
import com.acme.ecommerce.order.infrastructure.messaging.EventTypes;
import com.acme.ecommerce.order.infrastructure.messaging.inbox.ProcessedEventRepository;
import com.acme.ecommerce.payment.events.PaymentCompleted;
import com.acme.ecommerce.payment.events.PaymentFailed;
import com.acme.ecommerce.payment.events.PaymentRefunded;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import org.jboss.logging.Logger;

import java.time.Clock;
import java.util.UUID;

/**
 * Procesa UNA respuesta de Pagos dentro de UNA transacción: comprobar el Inbox + avisar al director + apuntar.
 * Desde el bloque 6e, quien decide qué pasa con el pedido es el ORQUESTADOR (la saga), no este handler:
 * en la coreografía (bloque 5), un PaymentCompleted aprobaba el pedido directamente.
 * Está en una clase APARTE del consumidor para que cada reintento (@Retry del consumidor)
 * abra una transacción NUEVA y lea la saga OTRA VEZ (la foto actual, no la vieja).
 */
@ApplicationScoped
public class PaymentEventsHandler {

    private static final Logger LOG = Logger.getLogger(PaymentEventsHandler.class);

    private final OrderSagaOrchestrator saga;
    private final ProcessedEventRepository inbox;
    private final Clock clock;

    public PaymentEventsHandler(OrderSagaOrchestrator saga, ProcessedEventRepository inbox, Clock clock) {
        this.saga = saga;
        this.inbox = inbox;
        this.clock = clock;
    }

    @Transactional
    public void handle(PaymentCompleted event) {
        if (isDuplicate(event.getEventId(), EventTypes.PAYMENT_COMPLETED, event.getOrderId())) {
            return;
        }
        LOG.infof("Payment completed for orderId=%s paymentId=%s amount=%s %s",
                event.getOrderId(), event.getPaymentId(), event.getAmount(), event.getCurrency());

        saga.onPaymentCompleted(event.getOrderId(), event.getPaymentId());

        inbox.markProcessed(event.getEventId(), EventTypes.PAYMENT_COMPLETED, clock.instant());
    }

    @Transactional
    public void handle(PaymentFailed event) {
        if (isDuplicate(event.getEventId(), EventTypes.PAYMENT_FAILED, event.getOrderId())) {
            return;
        }
        // reason es para el CÓDIGO: la saga lo guarda como motivo (cualquier motivo, incluido UNKNOWN, compensa).
        // detail es para las PERSONAS: va al log, nunca a un if.
        LOG.infof("Payment failed for orderId=%s reason=%s detail=%s",
                event.getOrderId(), event.getReason(), event.getDetail());

        saga.onPaymentFailed(event.getOrderId(), event.getReason().name());

        inbox.markProcessed(event.getEventId(), EventTypes.PAYMENT_FAILED, clock.instant());
    }

    /** Bloque 7d: Pagos confirma que devolvió el dinero de un cobro tardío -> la página del libro de devoluciones, DONE. */
    @Transactional
    public void handle(PaymentRefunded event) {
        if (isDuplicate(event.getEventId(), EventTypes.PAYMENT_REFUNDED, event.getOrderId())) {
            return;
        }
        LOG.infof("Payment refunded for orderId=%s paymentId=%s amount=%s %s",
                event.getOrderId(), event.getPaymentId(), event.getAmount(), event.getCurrency());

        saga.onPaymentRefunded(event.getOrderId(), event.getPaymentId());

        inbox.markProcessed(event.getEventId(), EventTypes.PAYMENT_REFUNDED, clock.instant());
    }

    /** Primera defensa (Inbox): ¿ya procesé ESTE mensaje (mismo eventId)? */
    private boolean isDuplicate(UUID eventId, String eventType, UUID orderId) {
        if (inbox.alreadyProcessed(eventId)) {
            LOG.infof("Duplicate %s ignored eventId=%s orderId=%s", eventType, eventId, orderId);
            return true;
        }
        return false;
    }
}
