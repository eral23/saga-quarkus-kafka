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
 * Consumidor de los comandos de pago enviados por el orquestador.
 * <ul>
 * <li>Errores transitorios: se reintentan con backoff exponencial.</li>
 * <li>Errores permanentes: se envían directamente a la DLQ.</li>
 * </ul>
 */
@ApplicationScoped
public class PaymentCommandsConsumer {

    private static final Logger LOG = Logger.getLogger(PaymentCommandsConsumer.class);

    private final PaymentCommandsHandler handler;

    public PaymentCommandsConsumer(PaymentCommandsHandler handler) {
        this.handler = handler;
    }

    /** La transacción se abre en el handler, una por cada intento. */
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
            default -> throw new UnsupportedCommandException(
                    "payment-commands does not accept " + command.getSchema().getFullName());
        }
    }
}
