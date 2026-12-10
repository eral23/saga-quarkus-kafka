package com.acme.ecommerce.order.infrastructure.persistence.panache;

import com.acme.ecommerce.order.domain.model.Refund;
import com.acme.ecommerce.order.domain.port.RefundRepository;
import io.quarkus.panache.common.Sort;
import jakarta.enterprise.context.ApplicationScoped;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Adaptador de salida (Hexagonal): implementa el puerto RefundRepository con Panache. El archivero del 2º libro. */
@ApplicationScoped
public class PanacheRefundRepository implements RefundRepository {

    /**
     * Los reembolsos PENDING parados desde antes de ?1. PENDING va como LITERAL (no como parámetro), igual que en
     * PanacheOrderSagaRepository: así PostgreSQL puede demostrar que la consulta encaja con el índice parcial de V7
     * (ix_order_refunds_pending ... WHERE status = 'PENDING') y usarlo.
     */
    private static final String STUCK = "status = com.acme.ecommerce.order.domain.model.RefundStatus.PENDING "
            + "and updatedAt < ?1";

    private final RefundEntityRepository entities;

    public PanacheRefundRepository(RefundEntityRepository entities) {
        this.entities = entities;
    }

    @Override
    public Optional<Refund> findByOrderId(UUID orderId) {
        Objects.requireNonNull(orderId, "orderId must not be null");
        return entities.findByIdOptional(orderId).map(PanacheRefundRepository::toDomain);
    }

    @Override
    public void save(Refund refund) {
        Objects.requireNonNull(refund, "refund must not be null");
        entities.findByIdOptional(refund.getOrderId()).ifPresentOrElse(
                existing -> existing.moveTo(refund.getStatus(), refund.getUpdatedAt(), refund.getTimeouts()),
                () -> entities.persist(new RefundEntity(refund.getOrderId(), refund.getPaymentId(), refund.getStatus(),
                        refund.getReason(), refund.getTimeouts(), refund.getCreatedAt(), refund.getUpdatedAt())));
    }

    @Override
    public List<Refund> findStuck(Instant cutoff, int limit) {
        Objects.requireNonNull(cutoff, "cutoff must not be null");
        if (limit <= 0) {
            throw new IllegalArgumentException("limit must be positive");
        }
        return entities.find(STUCK, Sort.ascending("updatedAt"), cutoff)   // los más antiguos primero
                .page(0, limit)
                .list()
                .stream()
                .map(PanacheRefundRepository::toDomain)
                .toList();
    }

    private static Refund toDomain(RefundEntity entity) {
        return Refund.restore(entity.getOrderId(), entity.getPaymentId(), entity.getStatus(), entity.getReason(),
                entity.getCreatedAt(), entity.getUpdatedAt(), entity.getTimeouts());
    }
}
