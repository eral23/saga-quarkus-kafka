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
 * Adaptador de ENTRADA (Hexagonal): la vuelta de la saga. Escucha a Pagos y pasa cada evento al handler.
 *
 * Qué pasa cuando algo falla:
 * - PASAJERO (p. ej. OptimisticLockException: "tu foto del pedido es vieja", o la BD no responde):
 *   @Retry lo reintenta (0,5 s -> 1 s -> 2 s). Cada intento es una transacción NUEVA que vuelve a leer.
 * - PERMANENTE (abortOn): el pedido o su saga no existen, o la noticia es imposible
 *   (p. ej. un PaymentCompleted que la saga nunca pidió: 🚨 la alarma de Ana).
 *   Reintentar no lo arregla: va directo a la DLQ.
 * - Si al final sigue fallando, la failure-strategy del canal (dead-letter-queue) copia el mensaje a la DLQ
 *   y el consumidor SIGUE con los demás.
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

    /**
     * Bloque 7d: Pagos devolvió el dinero. PERMANENTE: un reembolso que nunca pedimos (RefundNotFoundException)
     * o de OTRO cobro (IllegalRefundStateException) -> directo a la DLQ, sin reintentos.
     */
    @Incoming("payment-refunded-in")
    @Blocking
    @Retry(maxRetries = 3, delay = 500, abortOn = {RefundNotFoundException.class, IllegalRefundStateException.class})
    @ExponentialBackoff
    public void onPaymentRefunded(PaymentRefunded event) {
        handler.handle(event);
    }
}
