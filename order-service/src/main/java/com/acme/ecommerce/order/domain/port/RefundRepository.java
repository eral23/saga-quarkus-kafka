package com.acme.ecommerce.order.domain.port;

import com.acme.ecommerce.order.domain.model.Refund;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Puerto de salida (Hexagonal): el LIBRO DE DEVOLUCIONES de Ana (una página por pedido). */
public interface RefundRepository {

    Optional<Refund> findByOrderId(UUID orderId);

    /** Crea la página o, si ya existe, guarda su nuevo estado. */
    void save(Refund refund);

    /**
     * Lo que pregunta el SERENO en este libro: los reembolsos PENDING que no se mueven desde antes de {@code cutoff},
     * los más antiguos primero, como mucho {@code limit}. (En PostgreSQL usa el índice parcial de V7.)
     */
    List<Refund> findStuck(Instant cutoff, int limit);
}
