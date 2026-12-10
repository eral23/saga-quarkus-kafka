package com.acme.ecommerce.inventory.domain.port;

import com.acme.ecommerce.inventory.domain.model.StockItem;

import java.util.Collection;
import java.util.Map;

/** Puerto de salida (Hexagonal): el estante. El dominio dice QUÉ necesita; la infraestructura decide CÓMO. */
public interface StockRepository {

    /** El stock de esos productos, por productId. Un producto que NO existe simplemente no aparece en el mapa. */
    Map<String, StockItem> findByProductIds(Collection<String> productIds);

    /** Guarda el nuevo stock de un producto que ya existe. */
    void save(StockItem stockItem);
}
