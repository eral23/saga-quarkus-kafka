package com.acme.ecommerce.notification.infrastructure.messaging.kafka;

import com.acme.ecommerce.notification.application.RefundNotificationService;
import com.acme.ecommerce.notification.domain.exception.InvalidNotificationException;
import com.acme.ecommerce.notification.domain.model.RefundedPayment;
import com.acme.ecommerce.payment.events.PaymentRefunded;
import io.smallrye.faulttolerance.api.ExponentialBackoff;
import io.smallrye.reactive.messaging.annotations.Blocking;
import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.faulttolerance.Retry;
import org.eclipse.microprofile.reactive.messaging.Incoming;
import org.jboss.logging.Logger;

/**
 * Consumidor de los reembolsos publicados por payment-service.
 * <ul>
 * <li>Errores transitorios: se reintentan con backoff exponencial.</li>
 * <li>Errores permanentes: se envían directamente a la DLQ.</li>
 * </ul>
 */
@ApplicationScoped
public class PaymentRefundedConsumer {

    private static final Logger LOG = Logger.getLogger(PaymentRefundedConsumer.class);

    private final RefundNotificationService notifications;

    public PaymentRefundedConsumer(RefundNotificationService notifications) {
        this.notifications = notifications;
    }

    /** La transacción se abre en el servicio, una por cada intento. */
    @Incoming("payment-refunded-in")
    @Blocking
    @Retry(maxRetries = 3, delay = 500, abortOn = InvalidNotificationException.class)
    @ExponentialBackoff
    public void onPaymentRefunded(PaymentRefunded event) {
        LOG.debugf("Processing PaymentRefunded eventId=%s orderId=%s", event.getEventId(), event.getOrderId());
        notifications.notifyRefund(toNews(event));
    }

    /** Convierte el evento Avro en el modelo del dominio. */
    private static RefundedPayment toNews(PaymentRefunded event) {
        return new RefundedPayment(event.getEventId(), event.getOrderId(), event.getPaymentId(),
                event.getCustomerId(), event.getAmount(), event.getCurrency());
    }
}
