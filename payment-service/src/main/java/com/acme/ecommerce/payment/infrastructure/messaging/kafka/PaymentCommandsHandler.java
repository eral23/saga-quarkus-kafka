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
 * Procesa un comando en una única transacción: Inbox, cobro y Outbox.
 * Es independiente del consumidor para que cada reintento abra una transacción nueva.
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
        // Comando ya procesado: su respuesta se guardó en el Outbox.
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

    /** Procesa un reembolso. */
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
