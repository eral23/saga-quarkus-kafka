package com.acme.ecommerce.payment.infrastructure.messaging.kafka;

import com.acme.ecommerce.payment.application.ChargeOrderCommand;
import com.acme.ecommerce.payment.application.PaymentService;
import com.acme.ecommerce.payment.application.RefundOrderCommand;
import com.acme.ecommerce.payment.commands.ChargePayment;
import com.acme.ecommerce.payment.commands.RefundPayment;
import com.acme.ecommerce.payment.infrastructure.messaging.CommandTypes;
import com.acme.ecommerce.payment.infrastructure.messaging.inbox.ProcessedCommandRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import org.jboss.logging.Logger;

import java.time.Clock;

/**
 * Cumple UN comando dentro de UNA transacción: comprobar la libreta + cobrar + apuntar.
 * El sello del Inbox y la respuesta del Outbox van JUNTOS (si hay sello, hay respuesta).
 * Está en una clase APARTE del consumidor para que cada reintento (@Retry) abra una transacción NUEVA.
 */
@ApplicationScoped
public class PaymentCommandsHandler {

    private static final Logger LOG = Logger.getLogger(PaymentCommandsHandler.class);

    private final PaymentService paymentService;
    private final ProcessedCommandRepository inbox;
    private final Clock clock;

    public PaymentCommandsHandler(PaymentService paymentService, ProcessedCommandRepository inbox, Clock clock) {
        this.paymentService = paymentService;
        this.inbox = inbox;
        this.clock = clock;
    }

    @Transactional
    public void handle(ChargePayment command) {
        // Primera defensa (Inbox): ¿ya cumplí ESTE mensaje (mismo commandId)? Entonces la respuesta
        // ya está en el Outbox (se guardó en la misma transacción que el sello): no hay que repetirla.
        if (inbox.alreadyProcessed(command.getCommandId())) {
            LOG.infof("Duplicate ChargePayment ignored commandId=%s orderId=%s", command.getCommandId(), command.getOrderId());
            return;
        }

        paymentService.chargeOrder(new ChargeOrderCommand(
                command.getOrderId(),
                command.getCustomerId(),
                command.getAmount(),
                command.getCurrency()));

        inbox.markProcessed(command.getCommandId(), CommandTypes.CHARGE_PAYMENT, clock.instant());
    }

    /** Bloque 7d: "reembolsa". Las MISMAS dos defensas: el Inbox (mismo commandId) y el estado del recibo. */
    @Transactional
    public void handle(RefundPayment command) {
        if (inbox.alreadyProcessed(command.getCommandId())) {
            LOG.infof("Duplicate RefundPayment ignored commandId=%s orderId=%s", command.getCommandId(), command.getOrderId());
            return;
        }

        paymentService.refundOrder(new RefundOrderCommand(
                command.getOrderId(),
                command.getPaymentId(),
                command.getReason()));

        inbox.markProcessed(command.getCommandId(), CommandTypes.REFUND_PAYMENT, clock.instant());
    }
}
