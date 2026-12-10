package com.acme.ecommerce.order.application;

import com.acme.ecommerce.order.domain.exception.OrderNotFoundException;
import com.acme.ecommerce.order.domain.model.Order;
import com.acme.ecommerce.order.domain.model.OrderLine;
import com.acme.ecommerce.order.domain.port.OrderEventPublisher;
import com.acme.ecommerce.order.domain.port.OrderRepository;
import com.acme.ecommerce.order.domain.port.PageRequest;
import com.acme.ecommerce.order.domain.port.PageResult;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import org.jboss.logging.Logger;

import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Servicio de aplicación (casos de uso). Orquesta dominio + puertos.
 * No conoce HTTP, JSON, JPA ni Kafka.
 */
@ApplicationScoped
public class OrderService {

    private static final Logger LOG = Logger.getLogger(OrderService.class);

    private final OrderRepository orderRepository;
    private final OrderEventPublisher eventPublisher;
    private final OrderSagaOrchestrator saga;
    private final Clock clock;

    public OrderService(OrderRepository orderRepository, OrderEventPublisher eventPublisher,
                        OrderSagaOrchestrator saga, Clock clock) {
        this.orderRepository = orderRepository;
        this.eventPublisher = eventPublisher;
        this.saga = saga;
        this.clock = clock;
    }

    /** Crea un pedido sin control de idempotencia. */
    @Transactional
    public Order createOrder(CreateOrderCommand command) {
        return createOrder(command, null);
    }

    /** Crea un pedido de forma transaccional. Si la clave de idempotencia ya existe, devuelve el pedido original. */
    @Transactional
    public Order createOrder(CreateOrderCommand command, UUID idempotencyKey) {
        Objects.requireNonNull(command, "command must not be null");

        Optional<Order> found = orderRepository.findByIdempotencyKey(command.customerId(), idempotencyKey);
        if (found.isPresent()) {
            return found.get();
        }

        List<OrderLine> lines = command.lines().stream()
                .map(line -> new OrderLine(line.productId(), line.quantity(), line.unitPrice()))
                .toList();

        Order order = Order.create(command.customerId(), command.currency(), lines, clock);
        Order saved = orderRepository.save(order, idempotencyKey);

        // El pedido, el evento y la saga se guardan en la misma transacción.
        eventPublisher.publishOrderCreated(saved);
        saga.start(saved);

        LOG.infof("Order created orderId=%s customerId=%s total=%s %s",
                saved.getId(), saved.getCustomerId(), saved.getTotalAmount(), saved.getCurrency().getCurrencyCode());
        return saved;
    }

    /** Devuelve el pedido solo si pertenece al cliente; en caso contrario responde como si no existiera. */
    public Order getOrder(UUID orderId, UUID customerId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException(orderId));

        if (!order.getCustomerId().equals(customerId)) {
            throw new OrderNotFoundException(orderId);
        }

        return order;
    }

    /** Lista únicamente los pedidos del cliente. */
    public PageResult<Order> listOrders(UUID customerId, PageRequest pageRequest) {
        return orderRepository.findByCustomer(customerId, pageRequest);
    }
}
