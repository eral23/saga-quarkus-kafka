package com.acme.ecommerce.order.infrastructure.rest;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import io.restassured.config.JsonConfig;
import io.restassured.config.RestAssuredConfig;
import io.restassured.http.ContentType;
import io.restassured.path.json.config.JsonPathConfig;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.comparesEqualTo;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;

@QuarkusTest
@TestSecurity(user = OrdersResourceTest.ROSA)   // "eres Rosa": un pase de mentira
class OrdersResourceTest {

    static final String ROSA = "3f2b8c1e-9a4d-4f6e-8b7a-2c1d0e9f8a7b";

    private static final String ORDERS = "/api/v1/orders";
    private static final String PROBLEM_JSON = "application/problem+json";
    private static final RestAssuredConfig BIG_DECIMALS = RestAssuredConfig.config()
            .jsonConfig(JsonConfig.jsonConfig().numberReturnType(JsonPathConfig.NumberReturnType.BIG_DECIMAL));

    @Test
    void createOrder_returns201WithLocation_andTheOrderCanBeRetrieved() {
        String body = """
                {
                  "customerId": "%s",
                  "currency": "PEN",
                  "items": [
                    {"productId": "SKU-1001", "quantity": 2, "unitPrice": 49.9},
                    {"productId": "SKU-2002", "quantity": 1, "unitPrice": 15.50}
                  ]
                }""".formatted(ROSA);

        ExtractableResponse<Response> created = given().config(BIG_DECIMALS)
                .contentType(ContentType.JSON).body(body)
                .when().post(ORDERS)
                .then()
                .statusCode(201)
                .contentType(ContentType.JSON)
                .header("Location", matchesPattern(".*/api/v1/orders/[0-9a-f-]{36}$"))
                .body("status", equalTo("PENDING"))
                .body("totalAmount", comparesEqualTo(new BigDecimal("115.30")))
                .body("items[0].unitPrice", comparesEqualTo(new BigDecimal("49.90")))
                .body("items[0].lineTotal", comparesEqualTo(new BigDecimal("99.80")))
                .body("createdAt", notNullValue())
                .extract();

        String id = created.path("id");
        given().config(BIG_DECIMALS).when().get(created.header("Location"))
                .then()
                .statusCode(200)
                .body("id", equalTo(id))
                .body("currency", equalTo("PEN"))
                // Lo leído de PostgreSQL es exactamente lo que devolvió el POST
                .body("createdAt", equalTo(created.path("createdAt")))
                .body("totalAmount", comparesEqualTo(new BigDecimal("115.30")))
                .body("items[0].unitPrice", comparesEqualTo(new BigDecimal("49.90")));
    }

    @Test
    void createOrder_violatingTheContract_returns400ProblemWithFieldErrors() {
        String body = """
                {
                  "customerId": "%s",
                  "currency": "pen",
                  "items": [ {"productId": "SKU-1001", "quantity": 0, "unitPrice": 10} ]
                }""".formatted(UUID.randomUUID());

        given().contentType(ContentType.JSON).body(body)
                .when().post(ORDERS)
                .then()
                .statusCode(400)
                .contentType(PROBLEM_JSON)
                .body("type", endsWith("/problems/validation-error"))
                .body("status", equalTo(400))
                .body("instance", equalTo(ORDERS))
                .body("errors.field", hasItems("currency", "items[0].quantity"));
    }

    @Test
    void createOrder_withMissingRequiredField_returns400Problem() {
        String body = """
                { "currency": "PEN", "items": [ {"productId": "SKU-1001", "quantity": 1, "unitPrice": 10} ] }""";

        given().contentType(ContentType.JSON).body(body)
                .when().post(ORDERS)
                .then()
                .statusCode(400)
                .contentType(PROBLEM_JSON)
                .body("status", equalTo(400))
                .body("errors.field", hasItems("customerId"));
    }

    @Test
    void createOrder_withMalformedJson_returns400Problem() {
        given().contentType(ContentType.JSON).body("{ \"customerId\": ")
                .when().post(ORDERS)
                .then()
                .statusCode(400)
                .contentType(PROBLEM_JSON)
                .body("type", endsWith("/problems/malformed-request"));
    }

    @Test
    void createOrder_withDuplicatedProducts_returns422() {
        String body = """
                {
                  "customerId": "%s",
                  "currency": "PEN",
                  "items": [
                    {"productId": "SKU-1001", "quantity": 1, "unitPrice": 10},
                    {"productId": "SKU-1001", "quantity": 2, "unitPrice": 10}
                  ]
                }""".formatted(UUID.randomUUID());

        given().contentType(ContentType.JSON).body(body)
                .when().post(ORDERS)
                .then()
                .statusCode(422)
                .contentType(PROBLEM_JSON)
                .body("type", endsWith("/problems/business-rule-violation"))
                .body("errors", nullValue());
    }

    @Test
    void createOrder_withDecimalsNotAllowedByCurrency_returns422() {
        String body = """
                {
                  "customerId": "%s",
                  "currency": "JPY",
                  "items": [ {"productId": "SKU-1001", "quantity": 1, "unitPrice": 100.5} ]
                }""".formatted(UUID.randomUUID());

        given().contentType(ContentType.JSON).body(body)
                .when().post(ORDERS)
                .then()
                .statusCode(422)
                .contentType(PROBLEM_JSON);
    }

    @Test
    void getOrder_unknownId_returns404Problem() {
        given().when().get(ORDERS + "/" + UUID.randomUUID())
                .then()
                .statusCode(404)
                .contentType(PROBLEM_JSON)
                .body("type", endsWith("/problems/order-not-found"))
                .body("title", equalTo("Order not found"));
    }

    @Test
    void listOrders_returnsPage() {
        given().queryParam("page", 0).queryParam("size", 5)
                .when().get(ORDERS)
                .then()
                .statusCode(200)
                .contentType(ContentType.JSON)
                .body("page", equalTo(0))
                .body("size", equalTo(5))
                .body("items", notNullValue())
                .body("totalElements", notNullValue());
    }

    @Test
    void listOrders_withSizeOutOfRange_returns400Problem() {
        given().queryParam("size", 500)
                .when().get(ORDERS)
                .then()
                .statusCode(400)
                .contentType(PROBLEM_JSON)
                .body("errors.field", hasItems("size"));
    }

    @Test
    void unknownRoute_returns404AsProblemDetail() {
        given().when().get("/api/v1/does-not-exist")
                .then()
                .statusCode(404)
                .contentType(PROBLEM_JSON)
                .body("type", equalTo("about:blank"));
    }

    @Test
    void openApiEndpoint_servesTheStaticContract() {
        given().accept("application/yaml")
                .when().get("/q/openapi")
                .then()
                .statusCode(200)
                .body(containsString("title: Order Service API"))
                .body(containsString("operationId: createOrder"));
    }
}
