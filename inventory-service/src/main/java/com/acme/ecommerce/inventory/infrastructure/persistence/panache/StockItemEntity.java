package com.acme.ecommerce.inventory.infrastructure.persistence.panache;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(name = "stock_items")
public class StockItemEntity {

    /** SKU del producto. */
    @Id
    @Column(name = "product_id", nullable = false, updatable = false, length = 40)
    private String productId;

    @Column(name = "available", nullable = false)
    private int available;

    /** Bloqueo optimista: pedidos distintos pueden competir por el mismo producto. */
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

    /** Actualiza el stock disponible. */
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
