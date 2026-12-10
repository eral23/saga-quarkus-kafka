package com.acme.ecommerce.order.infrastructure.rest;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Verifica que dos peticiones con la misma clave de idempotencia generan un único pedido. */
@QuarkusTest
@TestSecurity(user = "3f2b8c1e-9a4d-4f6e-8b7a-2c1d0e9f8a7b")
class DoubleClickTest {

    @Test
    void twoClicksWithTheSameNumber_createOnlyOneOrder() {
        UUID number = UUID.randomUUID();
        String first = buy(number);
        String second = buy(number);

        assertEquals(first, second);

    }

    @Test
    void twoClicksAtTheVerySameTime_alsoCreateOnlyOneOrder_andBothSeeIt() throws Exception {
        ExecutorService twoFingers = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 5; round++) {
                UUID number = UUID.randomUUID();
                CountDownLatch go = new CountDownLatch(1);
                Future<String> first = twoFingers.submit(() -> { go.await(); return buy(number); });
                Future<String> second = twoFingers.submit(() -> { go.await(); return buy(number); });

                go.countDown();                                       // ambas peticiones a la vez

                assertEquals(first.get(), second.get());
            }
        } finally {
            twoFingers.shutdownNow();
        }
    }

    // ---------------- Métodos auxiliares ----------------

    /** Crea un pedido con la clave indicada y devuelve su identificador. */
    private static String buy(UUID number) {
        return given()
                .contentType(ContentType.JSON)
                .header("Idempotency-Key", number.toString())
                .body("""
                        {
                          "customerId": "3f2b8c1e-9a4d-4f6e-8b7a-2c1d0e9f8a7b",
                          "currency": "PEN",
                          "items": [ {"productId": "SKU-1001", "quantity": 2, "unitPrice": 49.90} ]
                        }""")
                .when().post("/api/v1/orders")
                .then().statusCode(201)
                .extract().path("id");
    }
}
