package com.acme.ecommerce.order.infrastructure.persistence.panache;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.UUID;

/** Repositorio Panache de {@link RefundEntity}. */
@ApplicationScoped
public class RefundEntityRepository implements PanacheRepositoryBase<RefundEntity, UUID> {
}
