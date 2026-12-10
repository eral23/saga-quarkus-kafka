package com.acme.ecommerce.order.domain.port;

import com.acme.ecommerce.order.domain.model.Refund;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Puerto de salida para la persistencia de los reembolsos. */
public interface RefundRepository {

    Optional<Refund> findByOrderId(UUID orderId);

    /** Crea o actualiza el reembolso. */
    void save(Refund refund);

    /** Reembolsos pendientes sin cambios desde antes de {@code cutoff}, ordenados por antigüedad. */
    List<Refund> findStuck(Instant cutoff, int limit);
}
