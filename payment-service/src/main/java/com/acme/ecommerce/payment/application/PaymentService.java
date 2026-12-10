package com.acme.ecommerce.payment.application;

import com.acme.ecommerce.payment.domain.exception.IllegalRefundException;
import com.acme.ecommerce.payment.domain.model.Payment;
import com.acme.ecommerce.payment.domain.port.PaymentEventPublisher;
import com.acme.ecommerce.payment.domain.port.PaymentRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.Objects;
import java.util.Optional;

/** Casos de uso de pagos. No depende de Kafka, Avro ni JPA. */
@ApplicationScoped
public class PaymentService {

    private static final Logger LOG = Logger.getLogger(PaymentService.class);

    private final PaymentRepository paymentRepository;
    private final PaymentEventPublisher eventPublisher;
    private final Clock clock;
    private final BigDecimal maxAmountPerPayment;

    /** El importe máximo por cobro se obtiene de la configuración. */
    public PaymentService(PaymentRepository paymentRepository, PaymentEventPublisher eventPublisher, Clock clock,
                          @ConfigProperty(name = "payment.max-amount-per-payment") BigDecimal maxAmountPerPayment) {
        this.paymentRepository = paymentRepository;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
        this.maxAmountPerPayment = maxAmountPerPayment;
    }

    /** Cobra un pedido. Si ya hay una transacción activa, se une a ella. */
    @Transactional
    public void chargeOrder(ChargeOrderCommand command) {
        Objects.requireNonNull(command, "command must not be null");

        // Cada pedido se cobra una sola vez. Si ya existe un cobro, se vuelve a publicar su resultado.
        Optional<Payment> existing = paymentRepository.findByOrderId(command.orderId());
        if (existing.isPresent()) {
            Payment payment = existing.get();
            LOG.warnf("Order already charged by Pagos (%s), not charging again; repeating the answer orderId=%s",
                    payment.getStatus(), command.orderId());
            announce(payment);
            return;
        }

        Payment payment = Payment.charge(command.orderId(), command.customerId(), command.amount(), command.currency(),
                maxAmountPerPayment, clock);
        // Los cobros rechazados también se registran.
        paymentRepository.save(payment);

        // El evento se guarda en la misma transacción (Outbox).
        announce(payment);
        if (payment.isCompleted()) {
            LOG.infof("Payment completed paymentId=%s orderId=%s amount=%s %s",
                    payment.getId(), payment.getOrderId(), payment.getAmount(), payment.getCurrency().getCurrencyCode());
        } else {
            LOG.infof("Payment declined paymentId=%s orderId=%s amount=%s %s reason=%s",
                    payment.getId(), payment.getOrderId(), payment.getAmount(), payment.getCurrency().getCurrencyCode(),
                    payment.getDeclineReason().orElseThrow());
        }
    }

    /** Reembolsa un cobro. Es idempotente: si ya estaba reembolsado, vuelve a publicar el resultado. */
    @Transactional
    public void refundOrder(RefundOrderCommand command) {
        Objects.requireNonNull(command, "command must not be null");

        Payment payment = paymentRepository.findByOrderId(command.orderId())
                .orElseThrow(() -> new IllegalRefundException("order " + command.orderId()
                        + " was never charged: there is nothing to refund"));

        boolean alreadyRefunded = payment.isRefunded();
        Payment refunded = payment.refund(command.paymentId(), clock);
         if (alreadyRefunded) {
            LOG.warnf("Payment already refunded, not refunding again; repeating the answer paymentId=%s orderId=%s",
                    payment.getId(), command.orderId());
        } else {
            paymentRepository.save(refunded);
            LOG.infof("Payment refunded paymentId=%s orderId=%s amount=%s %s reason=%s",
                    refunded.getId(), refunded.getOrderId(), refunded.getAmount(),
                    refunded.getCurrency().getCurrencyCode(), command.reason());
        }

        announce(refunded);
    }

    /** Publica el evento correspondiente al estado del pago. */
    private void announce(Payment payment) {
        Runnable announcement = switch (payment.getStatus()) {
            case COMPLETED -> () -> eventPublisher.publishPaymentCompleted(payment);
            case FAILED -> () -> eventPublisher.publishPaymentFailed(payment);
            case REFUNDED -> () -> eventPublisher.publishPaymentRefunded(payment);
        };
        announcement.run();
    }
}
