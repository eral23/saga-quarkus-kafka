package com.acme.ecommerce.order.infrastructure.persistence.panache;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.UUID;

/** El "almacenero" de Panache: sabe guardar y buscar OrderSagaEntity. */
@ApplicationScoped
public class OrderSagaEntityRepository implements PanacheRepositoryBase<OrderSagaEntity, UUID> {
}
