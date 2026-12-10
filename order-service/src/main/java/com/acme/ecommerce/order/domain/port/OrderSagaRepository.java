package com.acme.ecommerce.order.domain.port;

import com.acme.ecommerce.order.domain.model.OrderSaga;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Puerto de salida para la persistencia de las sagas. */
public interface OrderSagaRepository {

    Optional<OrderSaga> findByOrderId(UUID orderId);

    /** Crea o actualiza la saga. */
    void save(OrderSaga saga);

    /** Sagas abiertas sin cambios desde antes de {@code cutoff}, ordenadas por antigüedad. */
    List<OrderSaga> findStuck(Instant cutoff, int limit);
}
