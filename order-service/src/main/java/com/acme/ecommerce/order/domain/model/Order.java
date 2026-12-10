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

/**
 * Aggregate Root del pedido. Java puro: sin anotaciones de JPA, Jackson ni Avro.
 * Toda regla de negocio del pedido vive aquí, no en la entidad Panache ni en el DTO.
 */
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

    /**
     * Factory method: única forma de crear un pedido nuevo. Garantiza las invariantes
     * y que todo pedido nazca en estado PENDING (inicio de la saga).
     */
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

    /**
     * Reconstruye un pedido que YA existe (p. ej. leído de la base de datos).
     * A diferencia de {@link #create}: no inventa id, fechas ni estado (usa los guardados)
     * y no vuelve a aplicar las reglas de creación, porque esas reglas pueden cambiar con el tiempo.
     */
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
        // La BD guarda 4 decimales (49.9000): se devuelven a la escala de la moneda (49.90).
        // setScale sin redondeo: si hubiera un decimal real de más, falla en vez de cambiar el importe.
        List<OrderLine> restoredLines = lines.stream()
                .map(line -> new OrderLine(line.productId(), line.quantity(), line.unitPrice().setScale(fractionDigits)))
                .toList();
        return new Order(id, customerId, currency, restoredLines,
                totalAmount.setScale(fractionDigits), status, createdAt, updatedAt);
    }

    // ----------------------------------------------------------------------------------
    // Saga: el resultado del pago mueve el pedido. Solo se sale de PENDING, y una sola vez.
    //
    //              ┌──> APPROVED   (PaymentCompleted)
    //   PENDING ───┤
    //              └──> REJECTED   (PaymentFailed)
    //
    // El pedido es inmutable: cada cambio devuelve un Order NUEVO (como BigDecimal.add).
    // ----------------------------------------------------------------------------------

    /** Pagos cobró: el pedido queda APROBADO. */
    public Order approve(Clock clock) {
        return moveTo(OrderStatus.APPROVED, clock);
    }

    /** Pagos no pudo cobrar: el pedido queda RECHAZADO. */
    public Order reject(Clock clock) {
        return moveTo(OrderStatus.REJECTED, clock);
    }

    private Order moveTo(OrderStatus target, Clock clock) {
        Objects.requireNonNull(clock, "clock must not be null");
        if (status == target) {
            // La MISMA noticia dos veces no cambia nada (idempotente): 2ª defensa, detrás del Inbox.
            return this;
        }
        if (status != OrderStatus.PENDING) {
            // APPROVED -> REJECTED, REJECTED -> APPROVED, CANCELLED -> ...: imposible en esta saga.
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
