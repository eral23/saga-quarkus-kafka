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
 * Adaptador de ENTRADA (la puerta): escucha el topic payment-refunded con SU PROPIO grupo (notification-service).
 * order-service lee el MISMO topic con el grupo order-service: grupos distintos = cada uno recibe TODOS los eventos.
 * Pagos no sabe que este servicio existe: añadimos una reacción sin tocar al que publica.
 *
 * Qué pasa cuando algo falla:
 * - TRANSITORIO (la base de datos o el servidor de correo no responden): @Retry, con espera creciente.
 * - PERMANENTE (datos imposibles): abortOn = sin reintentos.
 * - Si al final sigue fallando, la failure-strategy del canal (dead-letter-queue) lo copia a la DLQ y SIGUE.
 */
@ApplicationScoped
public class PaymentRefundedConsumer {

    private static final Logger LOG = Logger.getLogger(PaymentRefundedConsumer.class);

    private final RefundNotificationService notifications;

    public PaymentRefundedConsumer(RefundNotificationService notifications) {
        this.notifications = notifications;
    }

    /** SIN @Transactional aquí: la transacción la abre el servicio, una NUEVA en cada intento. */
    @Incoming("payment-refunded-in")
    @Blocking
    @Retry(maxRetries = 3, delay = 500, abortOn = InvalidNotificationException.class)
    @ExponentialBackoff
    public void onPaymentRefunded(PaymentRefunded event) {
        LOG.debugf("Processing PaymentRefunded eventId=%s orderId=%s", event.getEventId(), event.getOrderId());
        notifications.notifyRefund(toNews(event));
    }

    /** Traduce el contrato (Avro) al idioma del servicio: de aquí para dentro nadie conoce Avro. */
    private static RefundedPayment toNews(PaymentRefunded event) {
        return new RefundedPayment(event.getEventId(), event.getOrderId(), event.getPaymentId(),
                event.getCustomerId(), event.getAmount(), event.getCurrency());
    }
}
