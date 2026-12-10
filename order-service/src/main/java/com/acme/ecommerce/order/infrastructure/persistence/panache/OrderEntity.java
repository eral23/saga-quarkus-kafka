package com.acme.ecommerce.order.infrastructure.persistence.panache;

import com.acme.ecommerce.order.domain.model.OrderStatus;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * Entidad JPA de la tabla "orders". Solo describe CÓMO se guarda un pedido;
 * las reglas de negocio siguen viviendo en el dominio ({@code Order}).
 */
@Entity
@Table(name = "orders")
public class OrderEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private OrderStatus status;

    @Column(name = "total_amount", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal totalAmount;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** El "número de cheque" de la compra (doble clic). Vacío en los pedidos anteriores a la V8. */
    @Column(name = "idempotency_key", updatable = false)
    private UUID idempotencyKey;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id")
    private List<OrderLineEntity> lines = new ArrayList<>();

    /**
     * Bloqueo optimista: el "número de versión" del pedido. NADIE lo toca a mano, lo gestiona Hibernate.
     * Al hacer UPDATE añade "AND version = <la que leí>": si otro guardó antes, falla en vez de pisarlo.
     * No llega al dominio: se lee y se escribe dentro de la MISMA transacción (la entidad sigue en memoria).
     */
    @Version
    @Column(name = "version", nullable = false)
    private long version;

    /** Exigido por JPA: Hibernate crea el objeto vacío y después rellena los campos. */
    protected OrderEntity() {
    }

    public OrderEntity(UUID id, UUID customerId, String currency, OrderStatus status,
                       BigDecimal totalAmount, Instant createdAt, Instant updatedAt) {
        this.id = id;
        this.customerId = customerId;
        this.currency = currency;
        this.status = status;
        this.totalAmount = totalAmount;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    /** Le pone su "número de cheque", antes de guardarlo por primera vez. */
    public void assignIdempotencyKey(UUID idempotencyKey) {
        this.idempotencyKey = idempotencyKey;
    }

    /** Añade una línea manteniendo sincronizados los dos lados de la relación. */
    public void addLine(OrderLineEntity line) {
        line.setOrder(this);
        lines.add(line);
    }

    /** Lo único que puede cambiar después de crear el pedido (lo usará la saga en el Módulo 4). */
    public void updateStatus(OrderStatus newStatus, Instant changedAt) {
        this.status = newStatus;
        this.updatedAt = changedAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public String getCurrency() {
        return currency;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public BigDecimal getTotalAmount() {
        return totalAmount;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public List<OrderLineEntity> getLines() {
        return Collections.unmodifiableList(lines);
    }

    public long getVersion() {
        return version;
    }
}
