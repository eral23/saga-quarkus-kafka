package com.acme.ecommerce.order.infrastructure.persistence.panache;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.UUID;

/** Repositorio Panache de {@link OrderEntity}, de uso interno de {@link PanacheOrderRepository}. */
@ApplicationScoped
public class OrderEntityRepository implements PanacheRepositoryBase<OrderEntity, UUID> {
}
