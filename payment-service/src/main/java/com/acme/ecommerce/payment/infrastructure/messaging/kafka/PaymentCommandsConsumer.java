package com.acme.ecommerce.payment.infrastructure.messaging.kafka;

import com.acme.ecommerce.payment.commands.ChargePayment;
import com.acme.ecommerce.payment.commands.RefundPayment;
import com.acme.ecommerce.payment.domain.exception.IllegalRefundException;
import com.acme.ecommerce.payment.domain.exception.InvalidPaymentException;
import io.smallrye.faulttolerance.api.ExponentialBackoff;
import io.smallrye.reactive.messaging.annotations.Blocking;
import jakarta.enterprise.context.ApplicationScoped;
import org.apache.avro.specific.SpecificRecord;
import org.eclipse.microprofile.faulttolerance.Retry;
import org.eclipse.microprofile.reactive.messaging.Incoming;
import org.jboss.logging.Logger;

/**
 * Adaptador de ENTRADA (Hexagonal): escucha el topic payment-commands, las órdenes del orquestador de la saga.
 * Desde el bloque 6d, Pagos ya NO escucha OrderCreated: cobraría ANTES de que Inventario reservara el stock.
 * Ahora solo cobra cuando el orquestador se lo MANDA (ChargePayment), y responde con PaymentCompleted/PaymentFailed.
 *
 * Llegan DOS tipos: ChargePayment ("cobra") y, desde el bloque 7d, RefundPayment ("reembolsa").
 * Por eso recibimos SpecificRecord y repartimos con un switch, igual que Inventario.
 *
 * Qué pasa cuando algo falla:
 * - TRANSITORIO (p. ej. la base de datos no responde): @Retry, con espera creciente (0,5 s -> 1 s -> 2 s).
 * - PERMANENTE (datos imposibles, un reembolso imposible, o un mensaje que no es un comando): abortOn = no se reintenta.
 * - Si al final sigue fallando, la failure-strategy del canal (dead-letter-queue) lo copia a la DLQ y SIGUE.
 */
@ApplicationScoped
public class PaymentCommandsConsumer {

    private static final Logger LOG = Logger.getLogger(PaymentCommandsConsumer.class);

    private final PaymentCommandsHandler handler;

    public PaymentCommandsConsumer(PaymentCommandsHandler handler) {
        this.handler = handler;
    }

    /** SIN @Transactional aquí: la transacción la abre el handler, una nueva en CADA intento. */
    @Incoming("payment-commands-in")
    @Blocking
    @Retry(maxRetries = 3, delay = 500,
            abortOn = {InvalidPaymentException.class, IllegalRefundException.class, UnsupportedCommandException.class})
    @ExponentialBackoff
    public void onCommand(SpecificRecord command) {
        switch (command) {
            case ChargePayment charge -> {
                LOG.debugf("Processing ChargePayment commandId=%s orderId=%s", charge.getCommandId(), charge.getOrderId());
                handler.handle(charge);
            }
            case RefundPayment refund -> {
                LOG.debugf("Processing RefundPayment commandId=%s orderId=%s", refund.getCommandId(), refund.getOrderId());
                handler.handle(refund);
            }
            // SpecificRecord no es "sealed", así que el default es obligatorio.
            default -> throw new UnsupportedCommandException(
                    "payment-commands does not accept " + command.getSchema().getFullName());
        }
    }
}
