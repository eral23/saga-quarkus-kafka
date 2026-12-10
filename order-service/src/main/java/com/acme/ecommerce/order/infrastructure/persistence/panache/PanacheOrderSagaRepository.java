package com.acme.ecommerce.order.infrastructure.persistence.panache;

import com.acme.ecommerce.order.domain.model.OrderSaga;
import com.acme.ecommerce.order.domain.port.OrderSagaRepository;
import io.quarkus.panache.common.Sort;
import jakarta.enterprise.context.ApplicationScoped;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Adaptador de salida (Hexagonal): implementa el puerto OrderSagaRepository con Panache. */
@ApplicationScoped
public class PanacheOrderSagaRepository implements OrderSagaRepository {

    /**
     * Las sagas ABIERTAS que no se mueven desde antes de ?1. Los pasos terminados van como LITERALES (no como
     * parámetros): así PostgreSQL puede demostrar que la consulta encaja con el índice parcial de V5
     * (ix_order_sagas_unfinished ... WHERE step NOT IN ('APPROVED', 'REJECTED')) y usarlo: el "fichero pequeño"
     * de páginas abiertas, aunque la tabla tenga millones de sagas terminadas.
     */
    private static final String STUCK = "step not in ("
            + "com.acme.ecommerce.order.domain.model.SagaStep.APPROVED, "
            + "com.acme.ecommerce.order.domain.model.SagaStep.REJECTED) "
            + "and updatedAt < ?1";

    private final OrderSagaEntityRepository entities;

    public PanacheOrderSagaRepository(OrderSagaEntityRepository entities) {
        this.entities = entities;
    }

    @Override
    public Optional<OrderSaga> findByOrderId(UUID orderId) {
        Objects.requireNonNull(orderId, "orderId must not be null");
        return entities.findByIdOptional(orderId).map(PanacheOrderSagaRepository::toDomain);
    }

    @Override
    public void save(OrderSaga saga) {
        Objects.requireNonNull(saga, "saga must not be null");
        String reason = saga.getRejectionReason().orElse(null);
        entities.findByIdOptional(saga.getOrderId()).ifPresentOrElse(
                existing -> existing.moveTo(saga.getStep(), reason, saga.getUpdatedAt(), saga.getTimeouts()),
                () -> entities.persist(new OrderSagaEntity(saga.getOrderId(), saga.getStep(), reason,
                        saga.getCreatedAt(), saga.getUpdatedAt(), saga.getTimeouts())));
    }

    @Override
    public List<OrderSaga> findStuck(Instant cutoff, int limit) {
        Objects.requireNonNull(cutoff, "cutoff must not be null");
        if (limit <= 0) {
            throw new IllegalArgumentException("limit must be positive");
        }
        return entities.find(STUCK, Sort.ascending("updatedAt"), cutoff)   // las más antiguas primero
                .page(0, limit)
                .list()
                .stream()
                .map(PanacheOrderSagaRepository::toDomain)
                .toList();
    }

    private static OrderSaga toDomain(OrderSagaEntity entity) {
        return OrderSaga.restore(entity.getOrderId(), entity.getStep(), entity.getRejectionReason(),
                entity.getCreatedAt(), entity.getUpdatedAt(), entity.getTimeouts());
    }
}
