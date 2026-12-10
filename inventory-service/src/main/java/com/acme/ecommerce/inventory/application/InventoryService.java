package com.acme.ecommerce.inventory.application;

import com.acme.ecommerce.inventory.domain.model.Reservation;
import com.acme.ecommerce.inventory.domain.model.ReservationLine;
import com.acme.ecommerce.inventory.domain.model.StockItem;
import com.acme.ecommerce.inventory.domain.port.InventoryEventPublisher;
import com.acme.ecommerce.inventory.domain.port.ReservationRepository;
import com.acme.ecommerce.inventory.domain.port.StockRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import org.jboss.logging.Logger;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Casos de uso de Inventario: reservar y liberar el stock de un pedido.
 * Coordina (lee -> el dominio decide -> guarda -> responde); las reglas viven en Reservation y StockItem.
 */
@ApplicationScoped
public class InventoryService {

    private static final Logger LOG = Logger.getLogger(InventoryService.class);

    private final StockRepository stock;
    private final ReservationRepository reservations;
    private final InventoryEventPublisher events;
    private final Clock clock;

    public InventoryService(StockRepository stock, ReservationRepository reservations,
                            InventoryEventPublisher events, Clock clock) {
        this.stock = stock;
        this.reservations = reservations;
        this.events = events;
        this.clock = clock;
    }

    /**
     * Reserva TODO o NADA. Si el pedido ya tiene una decisión (o una lápida), solo repite la respuesta.
     * Si ya hay una transacción (la del consumidor, en el 6c-2), se une a ella.
     */
    @Transactional
    public void reserveStock(ReserveStockCommand command) {
        Objects.requireNonNull(command, "command must not be null");

        // Segunda defensa (regla de negocio): cada pedido se decide UNA sola vez,
        // aunque llegue OTRO comando (otro commandId) para el mismo pedido.
        // No apartamos nada, pero REPETIMOS la respuesta: si el orquestador vuelve a preguntar,
        // lo más probable es que no le llegara la primera.
        Optional<Reservation> existing = reservations.findByOrderId(command.orderId());
        if (existing.isPresent()) {
            Reservation reservation = existing.get();
            LOG.warnf("Order already decided by Inventory (%s), nothing to reserve; repeating the answer orderId=%s",
                    reservation.getStatus(), command.orderId());
            answer(reservation);
            return;
        }

        Map<String, StockItem> shelf = stock.findByProductIds(productIds(command.lines()));
        Reservation reservation = Reservation.attempt(command.orderId(), command.lines(), shelf, clock);

        if (reservation.holdsStock()) {
            for (ReservationLine line : reservation.getLines()) {
                // ¡Recoger el resultado! StockItem es inmutable: take() devuelve uno NUEVO.
                stock.save(requireStock(shelf, line.productId()).take(line.quantity()));
            }
        }
        // Se guarda SIEMPRE, también si es REJECTED: el "no" también es una decisión que hay que recordar.
        reservations.save(reservation);
        answer(reservation);

        LOG.infof("Reservation %s orderId=%s lines=%s%s", reservation.getStatus(), reservation.getOrderId(),
                reservation.getLines(), reservation.getRejectionDetail().map(d -> " detail=" + d).orElse(""));
    }

    /** Compensación: devuelve al estante lo que se apartó. Idempotente: siempre responde StockReleased. */
    @Transactional
    public void releaseStock(UUID orderId) {
        Objects.requireNonNull(orderId, "orderId must not be null");

        Optional<Reservation> existing = reservations.findByOrderId(orderId);
        if (existing.isEmpty()) {
            // No hay nada que devolver, pero dejamos una LÁPIDA (ver Reservation.releasedWithoutReservation).
            Reservation tombstone = Reservation.releasedWithoutReservation(orderId, clock);
            reservations.save(tombstone);
            events.publishStockReleased(tombstone);
            LOG.warnf("Release for an order without a reservation: nothing to give back, tombstone saved orderId=%s", orderId);
            return;
        }

        Reservation current = existing.get();
        Reservation released = current.release(clock);
        if (current.holdsStock()) {
            Map<String, StockItem> shelf = stock.findByProductIds(productIds(current.getLines()));
            for (ReservationLine line : current.getLines()) {
                stock.save(requireStock(shelf, line.productId()).giveBack(line.quantity()));
            }
            reservations.save(released);
            LOG.infof("Reservation RESERVED -> RELEASED orderId=%s lines=%s", orderId, current.getLines());
        } else {
            LOG.infof("Reservation already %s, nothing to give back orderId=%s", current.getStatus(), orderId);
        }
        events.publishStockReleased(released);
    }

    /**
     * Responde con la VERDAD de la libreta: cada estado tiene SU respuesta.
     * Es un switch EXPRESIÓN (devuelve "qué publicar"), así que es exhaustivo:
     * si mañana añades un estado nuevo, no compila hasta que decidas qué se responde.
     */
    private void answer(Reservation reservation) {
        Consumer<Reservation> publish = switch (reservation.getStatus()) {
            case RESERVED -> events::publishStockReserved;
            case REJECTED -> events::publishStockRejected;
            case RELEASED -> events::publishStockReleased;
        };
        publish.accept(reservation);
    }

    private static List<String> productIds(List<ReservationLine> lines) {
        return lines.stream().map(ReservationLine::productId).toList();
    }

    private static StockItem requireStock(Map<String, StockItem> shelf, String productId) {
        StockItem item = shelf.get(productId);
        if (item == null) {
            throw new IllegalStateException("Product " + productId + " is no longer in the inventory");
        }
        return item;
    }
}
