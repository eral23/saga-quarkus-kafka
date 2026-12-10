package com.acme.ecommerce.order.infrastructure.persistence.panache;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.UUID;

/** El "almacenero" de Panache: sabe guardar y buscar RefundEntity. */
@ApplicationScoped
public class RefundEntityRepository implements PanacheRepositoryBase<RefundEntity, UUID> {
}
