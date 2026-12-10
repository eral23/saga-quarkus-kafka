package com.acme.ecommerce.order.domain.port;

import com.acme.ecommerce.order.domain.model.OrderSaga;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Puerto de salida (Hexagonal): la "memoria" del director (en qué paso va la saga de cada pedido). */
public interface OrderSagaRepository {

    Optional<OrderSaga> findByOrderId(UUID orderId);

    /** Crea la saga o, si ya existe, guarda su nuevo paso. */
    void save(OrderSaga saga);

    /**
     * Lo que pregunta el SERENO (bloque 7): las sagas SIN terminar que no se mueven desde antes de {@code cutoff},
     * las más antiguas primero, como mucho {@code limit}. (En PostgreSQL usa el índice parcial de V5.)
     */
    List<OrderSaga> findStuck(Instant cutoff, int limit);
}
