package com.acme.ecommerce.order.infrastructure.rest;

import com.acme.ecommerce.order.application.CreateOrderCommand;
import com.acme.ecommerce.order.application.OrderService;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.not;

/** El login: cada cliente ve SOLO sus pedidos, y quien no se identifica no ve nada. */
@QuarkusTest
class LoginTest {

    private static final String ROSA = "11111111-1111-1111-1111-111111111111";
    private static final String BETO = "22222222-2222-2222-2222-222222222222";

    @Test
    void withoutLogin_nobodyCanSeeTheOrders() {
        given().when().get("/api/v1/orders").then().statusCode(401);
    }

    @Test
    @TestSecurity(user = ROSA)                       // entra ROSA, con un pase válido
    void rosaCannotSeeBetosOrder() {
        UUID betosOrder = newOrderOf(BETO);          // Beto tiene un pedido

        given().when().get("/api/v1/orders/"+betosOrder).then().statusCode(404);

    }

    @Test
    @TestSecurity(user = ROSA)                       // entra ROSA
    void rosaSeesOnlyHerOwnOrdersInTheList() {
        newOrderOf(ROSA);                            // Rosa tiene un pedido…
        newOrderOf(BETO);                            // …y Beto otro

        given().when().get("/api/v1/orders").then().statusCode(200)
                .body("items", not(empty()))                          // Rosa SÍ ve los suyos…
                .body("items.customerId", everyItem(equalTo(ROSA)));  // …y TODOS son de Rosa
    }

    @Test
    @TestSecurity(user = ROSA)                           // entra ROSA…
    void theOrderIsAlwaysInTheNameOfWhoLoggedIn() {
        given().contentType(ContentType.JSON)
                .body("""
                        {
                          "customerId": "%s",
                          "currency": "PEN",
                          "items": [ {"productId": "SKU-1001", "quantity": 1, "unitPrice": 10.00} ]
                        }""".formatted(BETO))            // …pero la traviesa pone el número de BETO
                .when().post("/api/v1/orders")
                .then().statusCode(201)
                .body("customerId", equalTo(ROSA));      // el pedido tiene que quedar a nombre de ROSA
    }

    @Test
    @TestSecurity(user = ROSA)                           // entra ROSA
    void rosaAndBetoCanUseTheSameChequeNumber() {
        UUID cheque = UUID.randomUUID();
        newOrderOf(BETO, cheque);                        // Beto ya compró con ese número de cheque

        given().contentType(ContentType.JSON)
                .header("Idempotency-Key", cheque.toString())   // …y Rosa compra con el MISMO número
                .body("""
                        {
                          "customerId": "%s",
                          "currency": "PEN",
                          "items": [ {"productId": "SKU-1001", "quantity": 1, "unitPrice": 10.00} ]
                        }""".formatted(ROSA))
                .when().post("/api/v1/orders")
                .then().statusCode(201)
                .body("customerId", equalTo(ROSA));      // a Rosa le tiene que salir SU pedido
    }

    // ----------------------------------------------------------------- ayudante (ya hecho)

    @Inject
    OrderService orderService;

    /** Guarda un pedido de ese cliente, y devuelve el id del pedido. */
    private UUID newOrderOf(String customer) {
        return newOrderOf(customer, null);               // sin número de cheque
    }

    private UUID newOrderOf(String customer, UUID cheque) {
        return orderService.createOrder(new CreateOrderCommand(UUID.fromString(customer), "PEN",
                List.of(new CreateOrderCommand.Line("SKU-1001", 1, new BigDecimal("10.00")))), cheque).getId();
    }
}
