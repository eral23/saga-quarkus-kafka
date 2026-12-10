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
 * Procesa un evento de payment-service en una única transacción: Inbox, saga y Outbox.
 * Es independiente del consumidor para que cada reintento abra una transacción nueva.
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
        LOG.infof("Payment failed for orderId=%s reason=%s detail=%s",
                event.getOrderId(), event.getReason(), event.getDetail());

        saga.onPaymentFailed(event.getOrderId(), event.getReason().name());

        inbox.markProcessed(event.getEventId(), EventTypes.PAYMENT_FAILED, clock.instant());
    }

    /** Procesa la confirmación de un reembolso. */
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

    /** Comprueba en el Inbox si el evento ya fue procesado. */
    private boolean isDuplicate(UUID eventId, String eventType, UUID orderId) {
        if (inbox.alreadyProcessed(eventId)) {
            LOG.infof("Duplicate %s ignored eventId=%s orderId=%s", eventType, eventId, orderId);
            return true;
        }
        return false;
    }
}
