package com.acme.ecommerce.order.infrastructure.rest;

import com.acme.ecommerce.order.application.OrderService;
import com.acme.ecommerce.order.domain.exception.DuplicatePurchaseException;
import com.acme.ecommerce.order.domain.model.Order;
import com.acme.ecommerce.order.domain.port.PageRequest;
import com.acme.ecommerce.order.infrastructure.rest.generated.api.OrdersApi;
import com.acme.ecommerce.order.infrastructure.rest.generated.model.CreateOrderRequest;
import io.quarkus.security.Authenticated;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import org.eclipse.microprofile.faulttolerance.Retry;

import java.net.URI;
import java.util.UUID;

/** Adaptador REST. Implementa la interfaz generada desde el contrato OpenAPI. */
@Authenticated
@ApplicationScoped
public class OrdersResource implements OrdersApi {

    private final OrderService orderService;
    private final OrderRestMapper mapper;
    private final UriInfo uriInfo;
    private final SecurityIdentity identity;

    public OrdersResource(OrderService orderService, OrderRestMapper mapper, UriInfo uriInfo,
                          SecurityIdentity identity) {
        this.orderService = orderService;
        this.mapper = mapper;
        this.uriInfo = uriInfo;
        this.identity = identity;
    }

    // Reintenta si una petición concurrente registró antes la misma clave de idempotencia.
    @Retry(maxRetries = 1, retryOn = DuplicatePurchaseException.class)
    @Override
    public Response createOrder(CreateOrderRequest createOrderRequest, UUID idempotencyKey) {
        Order order = orderService.createOrder(mapper.toCommand(createOrderRequest,loggedInCustomer()), idempotencyKey);
        URI location = uriInfo.getAbsolutePathBuilder()
                .path(order.getId().toString())
                .build();
        return Response.created(location)
                .type(MediaType.APPLICATION_JSON_TYPE)
                .entity(mapper.toResponse(order))
                .build();
    }

    @Override
    public Response getOrderById(UUID orderId) {
        Order order = orderService.getOrder(orderId, loggedInCustomer());
        return Response.ok(mapper.toResponse(order), MediaType.APPLICATION_JSON_TYPE).build();
    }

    @Override
    public Response listOrders(Integer page, Integer size) {
        var result = orderService.listOrders(loggedInCustomer(), new PageRequest(page, size));
        return Response.ok(mapper.toPage(result), MediaType.APPLICATION_JSON_TYPE).build();
    }

    /** Identificador del cliente autenticado, obtenido del token. */
    private UUID loggedInCustomer() {
        return UUID.fromString(identity.getPrincipal().getName());
    }
}
