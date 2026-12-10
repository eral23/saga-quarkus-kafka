package com.acme.ecommerce.order.infrastructure.messaging.kafka;

import com.acme.ecommerce.order.domain.exception.IllegalOrderStateException;
import com.acme.ecommerce.order.domain.exception.IllegalRefundStateException;
import com.acme.ecommerce.order.domain.exception.IllegalSagaTransitionException;
import com.acme.ecommerce.order.domain.exception.OrderNotFoundException;
import com.acme.ecommerce.order.domain.exception.RefundNotFoundException;
import com.acme.ecommerce.order.domain.exception.SagaNotFoundException;
import com.acme.ecommerce.payment.events.PaymentCompleted;
import com.acme.ecommerce.payment.events.PaymentFailed;
import com.acme.ecommerce.payment.events.PaymentRefunded;
import io.smallrye.faulttolerance.api.ExponentialBackoff;
import io.smallrye.reactive.messaging.annotations.Blocking;
import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.faulttolerance.Retry;
import org.eclipse.microprofile.reactive.messaging.Incoming;

/**
 * Consumidor de las respuestas de payment-service.
 * <ul>
 * <li>Errores transitorios: se reintentan con backoff exponencial.</li>
 * <li>Errores permanentes: se envían directamente a la DLQ.</li>
 * </ul>
 */
@ApplicationScoped
public class PaymentEventsConsumer {

    private final PaymentEventsHandler handler;

    public PaymentEventsConsumer(PaymentEventsHandler handler) {
        this.handler = handler;
    }

    @Incoming("payment-completed-in")
    @Blocking
    @Retry(maxRetries = 3, delay = 500, abortOn = {SagaNotFoundException.class, IllegalSagaTransitionException.class,
            OrderNotFoundException.class, IllegalOrderStateException.class})
    @ExponentialBackoff
    public void onPaymentCompleted(PaymentCompleted event) {
        handler.handle(event);
    }

    @Incoming("payment-failed-in")
    @Blocking
    @Retry(maxRetries = 3, delay = 500, abortOn = {SagaNotFoundException.class, IllegalSagaTransitionException.class,
            OrderNotFoundException.class, IllegalOrderStateException.class})
    @ExponentialBackoff
    public void onPaymentFailed(PaymentFailed event) {
        handler.handle(event);
    }

    /** Confirmación de un reembolso. */
    @Incoming("payment-refunded-in")
    @Blocking
    @Retry(maxRetries = 3, delay = 500, abortOn = {RefundNotFoundException.class, IllegalRefundStateException.class})
    @ExponentialBackoff
    public void onPaymentRefunded(PaymentRefunded event) {
        handler.handle(event);
    }
}
