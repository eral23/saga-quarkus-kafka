# Sistema de pedidos con microservicios

[![tests](https://github.com/eral23/saga-quarkus-kafka/actions/workflows/tests.yml/badge.svg)](https://github.com/eral23/saga-quarkus-kafka/actions/workflows/tests.yml)

Una tienda online hecha con **cuatro servicios independientes** (pedidos, inventario, pagos y notificaciones). Cada uno tiene
su propia base de datos, y se comunican por **mensajes** con Kafka: si uno se cae, los demás siguen, y el trabajo pendiente
se retoma cuando vuelve.

**Java 21 · Quarkus · Kafka · PostgreSQL · Keycloak · Docker** — **150 tests automáticos**

## Arquitectura

```mermaid
flowchart TB
    cliente([Cliente])
    keycloak[Keycloak]
    order["order-service<br/>recibe pedidos y dirige la saga"]
    kafka{{"Kafka + Apicurio"}}
    inventory["inventory-service<br/>aparta y libera el stock"]
    payment["payment-service<br/>cobra y reembolsa"]
    notification["notification-service<br/>manda los correos"]

    cliente -- "usuario y clave" --> keycloak
    cliente -- "compra, con su token" --> order
    order <--> kafka
    kafka <--> inventory
    kafka <--> payment
    kafka --> notification
    order --- db1[(PostgreSQL)]
    inventory --- db2[(PostgreSQL)]
    payment --- db3[(PostgreSQL)]
    notification --- db4[(PostgreSQL)]
```

## El caso más difícil: el cobro que llega tarde

Pagos no responde, el sistema cancela el pedido y libera el stock... y **entonces** llega el cobro. El cliente ha pagado un
pedido cancelado. El sistema lo detecta y **devuelve el dinero solo**, una única vez aunque los mensajes se repitan:

```mermaid
sequenceDiagram
    actor C as Cliente
    participant O as order-service
    participant I as inventory-service
    participant P as payment-service
    participant N as notification-service
    C->>O: compra
    O->>I: aparta el stock
    I-->>O: apartado
    O->>P: cobra
    Note over P: caído
    O->>P: cobra (otras 3 veces)
    O->>I: libera el stock
    Note over O: pedido RECHAZADO
    Note over P: vuelve a funcionar
    P-->>O: ya cobré (¡tarde!)
    O->>P: reembolsa
    P-->>O: ya devolví el dinero
    P-->>N: ya devolví el dinero
    N->>C: correo de reembolso
```

## Qué problemas resuelve

| Problema | Solución | Dónde verlo |
|---|---|---|
| El cliente hace doble clic en *Comprar* | Llave de idempotencia + `UNIQUE` en la base de datos: **un solo pedido** | [`OrderService`](order-service/src/main/java/com/acme/ecommerce/order/application/OrderService.java) · [test](order-service/src/test/java/com/acme/ecommerce/order/infrastructure/rest/DoubleClickTest.java) |
| Un cliente intenta ver los pedidos de otro | Login con **OIDC** (Keycloak), y cada pedido comprueba su dueño | [`OrdersResource`](order-service/src/main/java/com/acme/ecommerce/order/infrastructure/rest/OrdersResource.java) · [test](order-service/src/test/java/com/acme/ecommerce/order/infrastructure/rest/LoginTest.java) |
| Kafka está caído justo después de cobrar | **Outbox**: el aviso se guarda en la misma transacción que el cobro | [`OutboxRelay`](payment-service/src/main/java/com/acme/ecommerce/payment/infrastructure/messaging/outbox/OutboxRelay.java) |
| Kafka entrega dos veces el mensaje *"cobra"* | **Inbox**: cada mensaje procesado se apunta, y el repetido se ignora | [`ProcessedCommandRepository`](payment-service/src/main/java/com/acme/ecommerce/payment/infrastructure/messaging/inbox/ProcessedCommandRepository.java) |
| El pago falla con el stock ya apartado | **Saga** orquestada con compensaciones: libera el stock | [`OrderSagaOrchestrator`](order-service/src/main/java/com/acme/ecommerce/order/application/OrderSagaOrchestrator.java) |
| Un servicio no contesta nunca | **Timeout**: pregunta otra vez, y si no, se rinde y lo deshace | [`SagaWatchman`](order-service/src/main/java/com/acme/ecommerce/order/infrastructure/scheduler/SagaWatchman.java) |
| Un mensaje no se puede procesar | Va a una **DLQ**, y una **alarma** avisa al equipo por correo | [`DeadLetterAlarm`](notification-service/src/main/java/com/acme/ecommerce/notification/infrastructure/messaging/kafka/DeadLetterAlarm.java) · [test](notification-service/src/test/java/com/acme/ecommerce/notification/infrastructure/messaging/kafka/DeadLetterAlarmTest.java) |
| Otro equipo cambia un mensaje sin avisar | Contratos **Avro** en Apicurio: los cambios que rompen algo se rechazan | [contratos](payment-service/src/main/avro) |

## Seguridad

El [laboratorio de seguridad](kafka-security-lab) levanta el sistema completo en modo producción, y lanza **10 ataques**
contra él: contraseñas equivocadas, pedidos y pagos falsos, tokens falsificados, un cliente que espía a otro... Los diez
quedan bloqueados.

- **Kafka:** cifrado (TLS), un usuario por servicio (SASL/SCRAM) y permisos mínimos (33 ACL).
- **API:** tokens JWT firmados por Keycloak. El cliente sale siempre del token, nunca del mensaje.
- **Secretos:** solo en variables de entorno.

## Pruébalo

Necesitas **Docker** encendido, **Java 21** y **Maven**.

**Los tests de un servicio** (Docker levanta solo lo que hace falta):
```powershell
cd order-service
mvn test
```

**El sistema completo** (Windows, PowerShell). Los pasos están explicados en el [README del laboratorio](kafka-security-lab):
```powershell
cd kafka-security-lab
.\1-generar-certificados.ps1
.\2-arrancar-infraestructura.ps1
.\3-crear-usuarios-y-permisos.ps1
.\4-registrar-esquemas.ps1
.\5-arrancar-servicios.ps1
.\6-crear-pedido.ps1            # tres compras: una aprobada y dos rechazadas
.\7-ataques.ps1                 # los 10 ataques
.\8-historia-de-rosa.ps1        # el cobro que llega tarde
.\9-apagar.ps1
```

## Tecnologías

| Para qué | Con qué |
|---|---|
| Servicios | Java 21, Quarkus (REST, Panache, Fault Tolerance, Scheduler, Mailer) |
| Mensajes | Apache Kafka, Avro, Apicurio Registry |
| Datos | PostgreSQL, Flyway |
| Login | Keycloak (OIDC, JWT) |
| API | OpenAPI (el contrato se escribe primero, y el código se genera de él) |
| Pruebas | JUnit, REST Assured, Testcontainers / Quarkus Dev Services |

## Lo que le falta para ser un producto real

- El cobro está **simulado**: no hay una pasarela de pago de verdad.
- El **precio** lo envía el cliente: debería salir de un catálogo.
- No tiene pantalla, solo API.
