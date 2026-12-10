package com.acme.ecommerce.order.infrastructure.persistence.panache;

import com.acme.ecommerce.order.domain.model.Order;
import com.acme.ecommerce.order.domain.port.OrderRepository;
import com.acme.ecommerce.order.domain.port.PageRequest;
import com.acme.ecommerce.order.domain.port.PageResult;
import io.quarkus.hibernate.orm.panache.PanacheQuery;
import io.quarkus.panache.common.Page;
import io.quarkus.panache.common.Sort;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Adaptador del puerto {@link OrderRepository} sobre PostgreSQL (Hibernate ORM + Panache).
 * Sustituye a InMemoryOrderRepository sin tocar dominio, servicio ni REST.
 * <p>
 * Habla "dominio" hacia fuera (Order) y "entidades" hacia dentro (OrderEntity),
 * traduciendo con {@link OrderEntityMapper}.
 */
@ApplicationScoped
public class PanacheOrderRepository implements OrderRepository {

    private static final Sort NEWEST_FIRST = Sort.descending("createdAt").and("id");

    private final OrderEntityRepository entities;
    private final OrderEntityMapper mapper;

    public PanacheOrderRepository(OrderEntityRepository entities, OrderEntityMapper mapper) {
        this.entities = entities;
        this.mapper = mapper;
    }

    @Override
    public Order save(Order order) {
        Objects.requireNonNull(order, "order must not be null");
        OrderEntity existing = entities.findById(order.getId());
        if (existing == null) {
            entities.persist(mapper.toEntity(order));
        } else {
            // Lo demás es inmutable (updatable = false): solo puede cambiar el estado.
            existing.updateStatus(order.getStatus(), order.getUpdatedAt());
        }
        return order;
    }

    @Override
    public Order save(Order order, UUID idempotencyKey) {
        Objects.requireNonNull(order, "order must not be null");
        OrderEntity entity = mapper.toEntity(order);
        entity.assignIdempotencyKey(idempotencyKey);
        entities.persist(entity);
        return order;
    }

    @Override
    public Optional<Order> findByIdempotencyKey(UUID idempotencyKey) {
        if (idempotencyKey == null) {
            return Optional.empty();
        }
        return entities.find("idempotencyKey", idempotencyKey).firstResultOptional().map(mapper::toDomain);
    }

    @Override
    public Optional<Order> findById(UUID orderId) {
        return entities.findByIdOptional(orderId).map(mapper::toDomain);
    }

    @Override
    public PageResult<Order> findAll(PageRequest pageRequest) {
        PanacheQuery<OrderEntity> query = entities.findAll(NEWEST_FIRST);
        List<Order> content = query.page(Page.of(pageRequest.page(), pageRequest.size()))
                .list()
                .stream()
                .map(mapper::toDomain)
                .toList();
        return new PageResult<>(content, pageRequest.page(), pageRequest.size(), query.count());
    }
}
