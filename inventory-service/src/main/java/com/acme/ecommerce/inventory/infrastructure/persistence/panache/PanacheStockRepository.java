package com.acme.ecommerce.inventory.infrastructure.persistence.panache;

import com.acme.ecommerce.inventory.domain.model.StockItem;
import com.acme.ecommerce.inventory.domain.port.StockRepository;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/** Implementación de {@link StockRepository} con Panache. */
@ApplicationScoped
public class PanacheStockRepository implements StockRepository {

    private final StockItemEntityRepository entities;

    public PanacheStockRepository(StockItemEntityRepository entities) {
        this.entities = entities;
    }

    @Override
    public Map<String, StockItem> findByProductIds(Collection<String> productIds) {
        Objects.requireNonNull(productIds, "productIds must not be null");
        if (productIds.isEmpty()) {
            return Map.of();
        }
        // Una única consulta para evitar el problema N+1.
        return entities.list("productId in ?1", productIds).stream()
                .collect(Collectors.toMap(StockItemEntity::getProductId,
                        entity -> new StockItem(entity.getProductId(), entity.getAvailable())));
    }

    @Override
    public void save(StockItem stockItem) {
        Objects.requireNonNull(stockItem, "stockItem must not be null");
        // La entidad ya está en el contexto de persistencia de la transacción.
        StockItemEntity entity = entities.findByIdOptional(stockItem.getProductId())
                .orElseThrow(() -> new IllegalStateException("Unknown product " + stockItem.getProductId()));
        entity.updateAvailable(stockItem.getAvailable());
    }
}
