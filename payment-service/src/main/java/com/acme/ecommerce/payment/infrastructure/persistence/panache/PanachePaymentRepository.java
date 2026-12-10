package com.acme.ecommerce.payment.infrastructure.persistence.panache;

import com.acme.ecommerce.payment.domain.model.Payment;
import com.acme.ecommerce.payment.domain.port.PaymentRepository;
import jakarta.enterprise.context.ApplicationScoped;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Adaptador de salida (Hexagonal): implementa el puerto PaymentRepository con Panache. */
@ApplicationScoped
public class PanachePaymentRepository implements PaymentRepository {

    private final PaymentEntityRepository entities;

    public PanachePaymentRepository(PaymentEntityRepository entities) {
        this.entities = entities;
    }

    /**
     * Cobro NUEVO -> INSERT. Cobro que YA existe (bloque 7d: un reembolso) -> solo cambia su estado y la fecha
     * de devolución; el resto de un cobro no cambia nunca. Antes del 7d, aquí solo había un persist (INSERT).
     */
    @Override
    public void save(Payment payment) {
        Objects.requireNonNull(payment, "payment must not be null");
        Instant refundedAt = payment.getRefundedAt().orElse(null);
        entities.findByIdOptional(payment.getId()).ifPresentOrElse(
                existing -> existing.changeStatus(payment.getStatus(), refundedAt),
                () -> entities.persist(new PaymentEntity(payment.getId(), payment.getOrderId(), payment.getCustomerId(),
                        payment.getAmount(), payment.getCurrency().getCurrencyCode(), payment.getStatus(),
                        payment.getDeclineReason().orElse(null), payment.getCreatedAt(), refundedAt)));
    }

    @Override
    public Optional<Payment> findByOrderId(UUID orderId) {
        Objects.requireNonNull(orderId, "orderId must not be null");
        return entities.find("orderId", orderId).firstResultOptional()
                .map(entity -> Payment.restore(entity.getId(), entity.getOrderId(), entity.getCustomerId(),
                        entity.getAmount(), entity.getCurrency(), entity.getStatus(), entity.getDeclineReason(),
                        entity.getCreatedAt(), entity.getRefundedAt()));
    }
}
