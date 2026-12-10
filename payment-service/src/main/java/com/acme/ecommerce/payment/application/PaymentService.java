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

/**
 * Servicio de aplicación (casos de uso) de Pagos. No conoce Kafka, Avro ni JPA.
 */
@ApplicationScoped
public class PaymentService {

    private static final Logger LOG = Logger.getLogger(PaymentService.class);

    private final PaymentRepository paymentRepository;
    private final PaymentEventPublisher eventPublisher;
    private final Clock clock;
    private final BigDecimal maxAmountPerPayment;

    /**
     * El límite llega de la configuración (payment.max-amount-per-payment) y se lo PASAMOS al dominio:
     * Payment decide con él, pero no sabe de dónde sale (no conoce application.properties).
     */
    public PaymentService(PaymentRepository paymentRepository, PaymentEventPublisher eventPublisher, Clock clock,
                          @ConfigProperty(name = "payment.max-amount-per-payment") BigDecimal maxAmountPerPayment) {
        this.paymentRepository = paymentRepository;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
        this.maxAmountPerPayment = maxAmountPerPayment;
    }

    /** Todo o nada. Si ya hay una transacción (la del consumidor), se une a ella. */
    @Transactional
    public void chargeOrder(ChargeOrderCommand command) {
        // (Si el cobro ya existe y está REFUNDED, el "repetir la respuesta" de abajo anuncia PaymentRefunded: la verdad.)
        Objects.requireNonNull(command, "command must not be null");

        // Segunda defensa (regla de negocio, 💺 el asiento ocupado): un pedido se intenta cobrar UNA sola vez,
        // aunque llegue OTRO comando (otro commandId) para el mismo pedido.
        // (Un cobro RECHAZADO también cuenta: no lo reintentamos por nuestra cuenta.)
        // No cobramos otra vez, pero REPETIMOS la respuesta (bloque 6d): si el orquestador vuelve a preguntar,
        // lo más probable es que no le llegara la primera. Hasta el 6d, aquí solo había un "return".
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
        // Se guarda SIEMPRE, también si es FAILED: el rechazo es un hecho del negocio y debe quedar registrado.
        paymentRepository.save(payment);

        // Anuncia el resultado DENTRO de esta transacción (Outbox): o se guardan el pago y su evento, o ninguno.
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

    /**
     * Devuelve el dinero de un pedido: la compensación de un cobro que llegó TARDE (bloque 7d). Todo o nada.
     * Si ya estaba devuelto, NO lo devuelve otra vez, pero REPITE la respuesta (igual que el cobro, bloque 6d).
     * Un reembolso imposible (nunca se cobró, otro paymentId...) lanza IllegalRefundException -> DLQ.
     */
    @Transactional
    public void refundOrder(RefundOrderCommand command) {
        Objects.requireNonNull(command, "command must not be null");

        // Por la fila de la partición, el "cobra" SIEMPRE llega antes que su "reembolsa": si no hay cobro, es imposible.
        Payment payment = paymentRepository.findByOrderId(command.orderId())
                .orElseThrow(() -> new IllegalRefundException("order " + command.orderId()
                        + " was never charged: there is nothing to refund"));

        boolean alreadyRefunded = payment.isRefunded();
        Payment refunded = payment.refund(command.paymentId(), clock);   // el recibo decide (y puede decir "imposible")
         if (alreadyRefunded) {
            LOG.warnf("Payment already refunded, not refunding again; repeating the answer paymentId=%s orderId=%s",
                    payment.getId(), command.orderId());
        } else {
            paymentRepository.save(refunded);
            LOG.infof("Payment refunded paymentId=%s orderId=%s amount=%s %s reason=%s",
                    refunded.getId(), refunded.getOrderId(), refunded.getAmount(),
                    refunded.getCurrency().getCurrencyCode(), command.reason());
        }

        // DENTRO de esta transacción (Outbox): o se guardan el REFUNDED y su anuncio, o ninguno.
        announce(refunded);
    }

    /**
     * Responde con la VERDAD guardada, según DÓNDE ESTÁ EL DINERO.
     * Switch EXPRESIÓN (devuelve "qué anunciar"): exhaustivo, así que si mañana alguien añade un estado
     * nuevo a PaymentStatus, esto NO COMPILA hasta que decida qué se anuncia. (Hasta el bloque 7d era un
     * if/else "cobrado o fallido": con REFUNDED, el else habría anunciado un reembolso como PaymentFailed.)
     */
    private void announce(Payment payment) {
        Runnable announcement = switch (payment.getStatus()) {
            case COMPLETED -> () -> eventPublisher.publishPaymentCompleted(payment);
            case FAILED -> () -> eventPublisher.publishPaymentFailed(payment);
            case REFUNDED -> () -> eventPublisher.publishPaymentRefunded(payment);
        };
        announcement.run();
    }
}
