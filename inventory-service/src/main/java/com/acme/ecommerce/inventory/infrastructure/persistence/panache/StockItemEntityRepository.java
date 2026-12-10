package com.acme.ecommerce.inventory.infrastructure.persistence.panache;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

/** El "almacenero" de Panache: sabe guardar y buscar StockItemEntity (la clave es el SKU, un String). */
@ApplicationScoped
public class StockItemEntityRepository implements PanacheRepositoryBase<StockItemEntity, String> {
}
