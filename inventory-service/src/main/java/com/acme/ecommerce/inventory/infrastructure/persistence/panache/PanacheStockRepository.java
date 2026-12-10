package com.acme.ecommerce.inventory.infrastructure.persistence.panache;

import com.acme.ecommerce.inventory.domain.model.StockItem;
import com.acme.ecommerce.inventory.domain.port.StockRepository;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/** Adaptador de salida (Hexagonal): implementa el puerto StockRepository con Panache. */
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
        // UNA sola consulta para todos los productos (no una por línea: evitamos el N+1).
        return entities.list("productId in ?1", productIds).stream()
                .collect(Collectors.toMap(StockItemEntity::getProductId,
                        entity -> new StockItem(entity.getProductId(), entity.getAvailable())));
    }

    @Override
    public void save(StockItem stockItem) {
        Objects.requireNonNull(stockItem, "stockItem must not be null");
        // findById no vuelve a la base de datos: la entidad ya está en la caché de ESTA transacción
        // (la leyó findByProductIds), con la version que se leyó entonces.
        StockItemEntity entity = entities.findByIdOptional(stockItem.getProductId())
                .orElseThrow(() -> new IllegalStateException("Unknown product " + stockItem.getProductId()));
        entity.updateAvailable(stockItem.getAvailable());
    }
}
