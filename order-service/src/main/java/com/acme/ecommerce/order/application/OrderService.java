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

    /** Sin "número de cheque": sin protección contra el doble clic. */
    @Transactional
    public Order createOrder(CreateOrderCommand command) {
        return createOrder(command, null);
    }

    /** Todo o nada: si algo falla a mitad, la base de datos no se queda con un pedido a medias. */
    @Transactional
    public Order createOrder(CreateOrderCommand command, UUID idempotencyKey) {
        Objects.requireNonNull(command, "command must not be null");

        // El doble clic: si YA hay un pedido con este número, devuelve ESE y no crees otro.
        Optional<Order> found = orderRepository.findByIdempotencyKey(command.customerId(), idempotencyKey);
        if (found.isPresent()) {
            return found.get();
        }

        List<OrderLine> lines = command.lines().stream()
                .map(line -> new OrderLine(line.productId(), line.quantity(), line.unitPrice()))
                .toList();

        Order order = Order.create(command.customerId(), command.currency(), lines, clock);
        Order saved = orderRepository.save(order, idempotencyKey);

        // Anuncia el hecho DENTRO de esta transacción: o se guardan el pedido y su evento, o ninguno.
        eventPublisher.publishOrderCreated(saved);
        // Bloque 6e: arranca la saga (el director pide a Inventario que reserve), TAMBIÉN en esta transacción:
        // pedido + OrderCreated + saga + ReserveStock se guardan juntos, o ninguno.
        saga.start(saved);

        LOG.infof("Order created orderId=%s customerId=%s total=%s %s",
                saved.getId(), saved.getCustomerId(), saved.getTotalAmount(), saved.getCurrency().getCurrencyCode());
        return saved;
    }

    // Aprobar / rechazar ya no están aquí (bloque 6e): quien decide cuándo termina un pedido es el
    // director de orquesta (OrderSagaOrchestrator), no un evento suelto de Pagos como en la coreografía.

    /** Cada cliente ve SOLO sus pedidos. Si pide uno de otro, se le contesta "no existe". */
    public Order getOrder(UUID orderId, UUID customerId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException(orderId));

        if (!order.getCustomerId().equals(customerId)) {
            throw new OrderNotFoundException(orderId);
        }

        return order;
    }

    /** La lista también: cada cliente ve SOLO sus pedidos. */
    public PageResult<Order> listOrders(UUID customerId, PageRequest pageRequest) {
        return orderRepository.findByCustomer(customerId, pageRequest);
    }
}
