package com.acme.ecommerce.inventory.infrastructure.persistence.panache;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(name = "stock_items")
public class StockItemEntity {

    /** El SKU es la clave: lo elige el catálogo, no lo inventamos nosotros. */
    @Id
    @Column(name = "product_id", nullable = false, updatable = false, length = 40)
    private String productId;

    @Column(name = "available", nullable = false)
    private int available;

    /**
     * Bloqueo OPTIMISTA (como en orders, bloque 5b): UPDATE ... WHERE product_id = ? AND version = ?
     * Aquí sí habrá carreras de verdad: dos pedidos DISTINTOS (en particiones distintas, en hilos distintos)
     * pueden querer la última unidad del MISMO producto a la vez.
     */
    @Version
    @Column(name = "version", nullable = false)
    private long version;

    /** Solo para JPA. */
    protected StockItemEntity() {
    }

    public StockItemEntity(String productId, int available) {
        this.productId = productId;
        this.available = available;
    }

    /** Dirty checking: el UPDATE (con la comprobación de version) se hace en el COMMIT. */
    public void updateAvailable(int available) {
        this.available = available;
    }

    public String getProductId() {
        return productId;
    }

    public int getAvailable() {
        return available;
    }

    public long getVersion() {
        return version;
    }
}
