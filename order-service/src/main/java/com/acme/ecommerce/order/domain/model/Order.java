package com.acme.ecommerce.order.domain.model;

import com.acme.ecommerce.order.domain.exception.IllegalOrderStateException;
import com.acme.ecommerce.order.domain.exception.InvalidOrderException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Currency;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Aggregate root del pedido. Contiene las reglas de negocio y no depende de ningún framework. */
public final class Order {

    private final UUID id;
    private final UUID customerId;
    private final Currency currency;
    private final List<OrderLine> lines;
    private final BigDecimal totalAmount;
    private final OrderStatus status;
    private final Instant createdAt;
    private final Instant updatedAt;

    private Order(UUID id, UUID customerId, Currency currency, List<OrderLine> lines,
                  BigDecimal totalAmount, OrderStatus status, Instant createdAt, Instant updatedAt) {
        this.id = id;
        this.customerId = customerId;
        this.currency = currency;
        this.lines = lines;
        this.totalAmount = totalAmount;
        this.status = status;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    /** Crea un pedido nuevo en estado PENDING validando sus invariantes. */
    public static Order create(UUID customerId, String currencyCode, List<OrderLine> lines, Clock clock) {
        Objects.requireNonNull(customerId, "customerId must not be null");
        Objects.requireNonNull(lines, "lines must not be null");
        Objects.requireNonNull(clock, "clock must not be null");

        Currency currency = parseCurrency(currencyCode);
        if (lines.isEmpty()) {
            throw new InvalidOrderException("An order must contain at least one line");
        }
        ensureNoDuplicatedProducts(lines);

        int fractionDigits = currency.getDefaultFractionDigits();
        List<OrderLine> normalizedLines = lines.stream()
                .map(line -> normalizeScale(line, currency, fractionDigits))
                .toList();

        BigDecimal total = normalizedLines.stream()
                .map(OrderLine::lineTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(fractionDigits);

        Instant now = clock.instant();
        return new Order(UUID.randomUUID(), customerId, currency, normalizedLines,
                total, OrderStatus.PENDING, now, now);
    }

    /** Reconstruye un pedido persistido, sin aplicar de nuevo las reglas de creación. */
    public static Order restore(UUID id, UUID customerId, String currencyCode, List<OrderLine> lines,
                                BigDecimal totalAmount, OrderStatus status, Instant createdAt, Instant updatedAt) {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(customerId, "customerId must not be null");
        Objects.requireNonNull(currencyCode, "currencyCode must not be null");
        Objects.requireNonNull(lines, "lines must not be null");
        Objects.requireNonNull(totalAmount, "totalAmount must not be null");
        Objects.requireNonNull(status, "status must not be null");
        Objects.requireNonNull(createdAt, "createdAt must not be null");
        Objects.requireNonNull(updatedAt, "updatedAt must not be null");

        Currency currency = Currency.getInstance(currencyCode);
        int fractionDigits = currency.getDefaultFractionDigits();
        // La base de datos guarda 4 decimales: se restaura la escala de la moneda, sin redondear el importe.
        List<OrderLine> restoredLines = lines.stream()
                .map(line -> new OrderLine(line.productId(), line.quantity(), line.unitPrice().setScale(fractionDigits)))
                .toList();
        return new Order(id, customerId, currency, restoredLines,
                totalAmount.setScale(fractionDigits), status, createdAt, updatedAt);
    }

    // Transiciones permitidas: PENDING -> APPROVED o REJECTED. Cada cambio devuelve una nueva instancia.

    /** Aprueba el pedido. */
    public Order approve(Clock clock) {
        return moveTo(OrderStatus.APPROVED, clock);
    }

    /** Rechaza el pedido. */
    public Order reject(Clock clock) {
        return moveTo(OrderStatus.REJECTED, clock);
    }

    private Order moveTo(OrderStatus target, Clock clock) {
        Objects.requireNonNull(clock, "clock must not be null");
        if (status == target) {
            // Operación idempotente ante eventos repetidos.
            return this;
        }
        if (status != OrderStatus.PENDING) {
            throw new IllegalOrderStateException(id, status, target);
        }
        return new Order(id, customerId, currency, lines, totalAmount, target, createdAt, clock.instant());
    }

    private static Currency parseCurrency(String currencyCode) {
        if (currencyCode == null) {
            throw new InvalidOrderException("currency must not be null");
        }
        try {
            Currency currency = Currency.getInstance(currencyCode);
            if (currency.getDefaultFractionDigits() < 0) {
                throw new InvalidOrderException("Currency " + currencyCode + " is not a monetary currency");
            }
            return currency;
        } catch (IllegalArgumentException e) {
            throw new InvalidOrderException("Unknown ISO 4217 currency: " + currencyCode, e);
        }
    }

    private static void ensureNoDuplicatedProducts(List<OrderLine> lines) {
        Set<String> seen = new HashSet<>();
        for (OrderLine line : lines) {
            if (!seen.add(line.productId())) {
                throw new InvalidOrderException(
                        "Product " + line.productId() + " appears more than once; merge the quantities into one line");
            }
        }
    }

    /** Rechaza precios con más decimales de los que admite la moneda (p. ej. JPY = 0, PEN = 2). */
    private static OrderLine normalizeScale(OrderLine line, Currency currency, int fractionDigits) {
        BigDecimal price = line.unitPrice().stripTrailingZeros();
        if (price.scale() > fractionDigits) {
            throw new InvalidOrderException("unitPrice " + line.unitPrice() + " of product " + line.productId()
                    + " has more than " + fractionDigits + " decimals allowed for " + currency.getCurrencyCode());
        }
        return new OrderLine(line.productId(), line.quantity(), price.setScale(fractionDigits));
    }

    public UUID getId() {
        return id;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public Currency getCurrency() {
        return currency;
    }

    public List<OrderLine> getLines() {
        return lines;
    }

    public BigDecimal getTotalAmount() {
        return totalAmount;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        return o instanceof Order other && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    @Override
    public String toString() {
        return "Order{id=" + id + ", customerId=" + customerId + ", status=" + status
                + ", total=" + totalAmount + " " + currency.getCurrencyCode() + ", lines=" + lines.size() + '}';
    }
}
