package com.acme.ecommerce.inventory.domain.port;

import com.acme.ecommerce.inventory.domain.model.StockItem;

import java.util.Collection;
import java.util.Map;

/** Puerto de salida para la persistencia del stock. */
public interface StockRepository {

    /** Stock por producto; los inexistentes no aparecen en el resultado. */
    Map<String, StockItem> findByProductIds(Collection<String> productIds);

    /** Actualiza el stock de un producto existente. */
    void save(StockItem stockItem);
}
