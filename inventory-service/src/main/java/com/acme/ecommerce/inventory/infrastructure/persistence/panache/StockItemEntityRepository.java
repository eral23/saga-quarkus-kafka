package com.acme.ecommerce.inventory.infrastructure.persistence.panache;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

/** Repositorio Panache de {@link StockItemEntity}. */
@ApplicationScoped
public class StockItemEntityRepository implements PanacheRepositoryBase<StockItemEntity, String> {
}
