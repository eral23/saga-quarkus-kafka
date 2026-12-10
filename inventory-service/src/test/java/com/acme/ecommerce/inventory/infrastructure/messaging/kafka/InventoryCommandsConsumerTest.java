package com.acme.ecommerce.inventory.infrastructure.messaging.kafka;

import com.acme.ecommerce.inventory.commands.ReleaseStock;
import com.acme.ecommerce.inventory.commands.ReserveStock;
import com.acme.ecommerce.inventory.commands.StockLine;
import com.acme.ecommerce.inventory.events.StockRejected;
import com.acme.ecommerce.inventory.events.StockRejectionReason;
import com.acme.ecommerce.inventory.events.StockReserved;
import com.acme.ecommerce.inventory.infrastructure.messaging.inbox.ProcessedCommandRepository;
import com.acme.ecommerce.inventory.infrastructure.messaging.outbox.OutboxEventRepository;
import com.acme.ecommerce.inventory.infrastructure.persistence.panache.ReservationEntityRepository;
import com.acme.ecommerce.inventory.infrastructure.persistence.panache.StockItemEntity;
import com.acme.ecommerce.inventory.infrastructure.persistence.panache.StockItemEntityRepository;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.apache.avro.specific.SpecificRecord;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
class InventoryCommandsConsumerTest {

    @Inject
    TestInventoryCommandsProducer orchestrator;

    @Inject
    TestInventoryEventsReader answers;

    @Inject
    TestDlqReader dlq;

    @Inject
    StockItemEntityRepository stockItems;

    @Inject
    ReservationEntityRepository reservations;

    @Inject
    ProcessedCommandRepository inbox;

    @Inject
    OutboxEventRepository outbox;

    @Test
    void aReserveStock_isAnsweredWithStockReserved_onInventoryEvents() {
        String apples = aProductWith(10);
        UUID orderId = UUID.randomUUID();
        ReserveStock command = aReserveStock(orderId, apples, 3);

        orchestrator.send(orderId.toString(), command);

        waitUntil(() -> answers.typesFor(orderId).equals(List.of("StockReserved")));
        ConsumerRecord<String, SpecificRecord> answer = answers.answersFor(orderId).get(0);
        assertEquals(orderId.toString(), answer.key(), "key = orderId: the answers of one order stay in order");
        assertInstanceOf(StockReserved.class, answer.value(), "the reader gets the REAL class, not a GenericRecord");
        assertEquals(7, available(apples));
        assertEquals(1, inboxEntriesFor(command.getCommandId()));
    }

    @Test
    void theSameCommandThreeTimes_takesTheStockOnce_andAnswersOnce() {
        String apples = aProductWith(10);
        UUID orderId = UUID.randomUUID();
        ReserveStock command = aReserveStock(orderId, apples, 2);
        String key = orderId.toString();

        // 3 copias del MISMO mensaje (mismo commandId): Kafka entrega "al menos una vez".
        orchestrator.send(key, command);
        orchestrator.send(key, command);
        orchestrator.send(key, command);
        waitBehindSentinel(key);

        assertEquals(8, available(apples), "🎟️ the torn ticket: the Inbox ignores the 2 copies");
        assertEquals(1, inboxEntriesFor(command.getCommandId()));
        assertEquals(1, outboxNotesFor(orderId), "one decision -> ONE answer (the copies don't repeat it)");
    }

    @Test
    void reserveThenRelease_answersArriveInTheSameOrder() {
        String apples = aProductWith(10);
        UUID orderId = UUID.randomUUID();
        String key = orderId.toString();

        // Mismo topic + misma key = misma partición: el Release NO puede adelantarse al Reserve.
        orchestrator.send(key, aReserveStock(orderId, apples, 4));
        orchestrator.send(key, aReleaseStock(orderId));

        waitUntil(() -> answers.typesFor(orderId).size() == 2);
        assertEquals(List.of("StockReserved", "StockReleased"), answers.typesFor(orderId));
        assertEquals(10, available(apples), "the units are back on the shelf");
    }

    @Test
    void notEnoughStock_isAnsweredWithStockRejected_notWithTheDlq() {
        String apples = aProductWith(1);
        UUID orderId = UUID.randomUUID();

        orchestrator.send(orderId.toString(), aReserveStock(orderId, apples, 5));

        waitUntil(() -> answers.typesFor(orderId).equals(List.of("StockRejected")));
        StockRejected rejected = (StockRejected) answers.answersFor(orderId).get(0).value();
        assertEquals(StockRejectionReason.OUT_OF_STOCK, rejected.getReason());
        assertEquals(1, available(apples));
        assertTrue(dlq.findByKey(orderId.toString()).isEmpty(), "a business 'no' is NOT a poison message");
    }

    @Test
    void anImpossibleCommand_goesToTheDlq_andTheConsumerKeepsWorking() {
        String apples = aProductWith(10);
        UUID orderId = UUID.randomUUID();
        String key = orderId.toString();
        ReserveStock poison = aReserveStock(orderId, apples, 0);   // cantidad 0: datos IMPOSIBLES

        orchestrator.send(key, poison);
        waitBehindSentinel(key);   // si el centinela se procesa, el veneno NO bloqueó la partición

        assertEquals(10, available(apples));
        assertEquals(0, reservationsFor(orderId));
        assertEquals(0, inboxEntriesFor(poison.getCommandId()), "the rollback leaves nothing in the Inbox");

        waitUntil(() -> dlq.findByKey(key).isPresent());
        ConsumerRecord<String, SpecificRecord> deadLetter = dlq.findByKey(key).orElseThrow();
        assertInstanceOf(ReserveStock.class, deadLetter.value(), "the DLQ keeps the original command, in Avro");
        String reason = TestDlqReader.header(deadLetter, "dead-letter-reason");
        assertTrue(reason != null && reason.contains("quantity must be positive"), "unexpected reason: " + reason);
    }

    @Test
    void aMessageThatIsNotACommand_goesToTheDlq() {
        UUID orderId = UUID.randomUUID();
        String key = orderId.toString();
        // Un EVENTO publicado por error en el topic de COMANDOS.
        StockReserved wrongTopic = StockReserved.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Instant.now().truncatedTo(ChronoUnit.MICROS))
                .setOrderId(orderId)
                .build();

        orchestrator.send(key, wrongTopic);

        waitUntil(() -> dlq.findByKey(key).isPresent());
        ConsumerRecord<String, SpecificRecord> deadLetter = dlq.findByKey(key).orElseThrow();
        assertEquals(UnsupportedCommandException.class.getName(),
                TestDlqReader.header(deadLetter, "dead-letter-exception-class-name"));
        assertTrue(TestDlqReader.header(deadLetter, "dead-letter-reason")
                .contains("does not accept com.acme.ecommerce.inventory.events.StockReserved"));
    }

    @Test
    void eachTypeGetsItsOwnContractInTheRegistry() throws Exception {
        String apples = aProductWith(10);
        UUID orderId = UUID.randomUUID();
        orchestrator.send(orderId.toString(), aReserveStock(orderId, apples, 1));
        orchestrator.send(orderId.toString(), aReleaseStock(orderId));
        waitUntil(() -> answers.typesFor(orderId).size() == 2);

        String artifacts = registryArtifacts();

        // TopicRecordIdStrategy: "<topic>-<Tipo>", y el grupo es el namespace del contrato.
        for (String expected : List.of("inventory-commands-ReserveStock", "inventory-commands-ReleaseStock",
                "inventory-events-StockReserved", "inventory-events-StockReleased",
                "com.acme.ecommerce.inventory.events", "com.acme.ecommerce.inventory.commands")) {
            assertTrue(artifacts.contains(expected), "missing " + expected + " in " + artifacts);
        }
        assertFalse(artifacts.contains("inventory-events-value"), "no single 'one contract per topic' artifact");
    }

    // ----------------------------------------------------------------- ayudantes

    /**
     * Un "centinela" (🧹 el coche escoba): OTRO pedido enviado con la MISMA key -> misma partición ->
     * se procesa DESPUÉS de los mensajes anteriores. Cuando el centinela ya tiene reserva, los anteriores
     * ya se procesaron (orden garantizado dentro de una partición).
     */
    private void waitBehindSentinel(String key) {
        UUID sentinelOrder = UUID.randomUUID();
        orchestrator.send(key, aReserveStock(sentinelOrder, aProductWith(1), 1));
        waitUntil(() -> reservationsFor(sentinelOrder) == 1);
    }

    private String aProductWith(int available) {
        String productId = "TEST-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        QuarkusTransaction.requiringNew().run(() -> stockItems.persist(new StockItemEntity(productId, available)));
        return productId;
    }

    private int available(String productId) {
        return QuarkusTransaction.requiringNew().call(() -> stockItems.findById(productId).getAvailable());
    }

    private long reservationsFor(UUID orderId) {
        return QuarkusTransaction.requiringNew().call(() -> reservations.count("orderId", orderId));
    }

    private long inboxEntriesFor(UUID commandId) {
        return QuarkusTransaction.requiringNew().call(() -> inbox.count("commandId", commandId));
    }

    private long outboxNotesFor(UUID orderId) {
        return QuarkusTransaction.requiringNew().call(() -> outbox.count("messageKey", orderId.toString()));
    }

    /** Lista de contratos del Apicurio de Dev Services (la misma API REST que usa el lab). */
    private static String registryArtifacts() throws Exception {
        String url = ConfigProvider.getConfig()
                .getValue("mp.messaging.connector.smallrye-kafka.apicurio.registry.url", String.class);
        String base = url.contains("/apis/registry/v3") ? url : url.replaceAll("/+$", "") + "/apis/registry/v3";
        HttpResponse<String> response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create(base + "/search/artifacts?limit=200")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode(), "registry search failed: " + response.body());
        return response.body();
    }

    private static void waitUntil(BooleanSupplier condition) {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(30));
        while (!condition.getAsBoolean()) {
            assertTrue(Instant.now().isBefore(deadline), "timed out waiting for the consumer");
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
    }

    private static ReserveStock aReserveStock(UUID orderId, String productId, int quantity) {
        return ReserveStock.newBuilder()
                .setCommandId(UUID.randomUUID())
                .setIssuedAt(Instant.now().truncatedTo(ChronoUnit.MICROS))
                .setOrderId(orderId)
                .setLines(List.of(StockLine.newBuilder().setProductId(productId).setQuantity(quantity).build()))
                .build();
    }

    private static ReleaseStock aReleaseStock(UUID orderId) {
        return ReleaseStock.newBuilder()
                .setCommandId(UUID.randomUUID())
                .setIssuedAt(Instant.now().truncatedTo(ChronoUnit.MICROS))
                .setOrderId(orderId)
                .build();
    }
}
