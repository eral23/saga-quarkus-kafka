package com.acme.ecommerce.order.infrastructure.persistence.panache;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.UUID;

/** Repositorio Panache de {@link OrderSagaEntity}. */
@ApplicationScoped
public class OrderSagaEntityRepository implements PanacheRepositoryBase<OrderSagaEntity, UUID> {
}
