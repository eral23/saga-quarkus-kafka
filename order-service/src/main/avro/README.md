# Contratos de mensajes de order-service

| Archivo | Dueño | Topic | order-service... |
|---|---|---|---|
| `order-created.avsc` | **order-service** | `order-created` | lo **publica** (es el ORIGINAL) |
| `payment-completed.avsc` | **payment-service** | `payment-completed` | lo **consume** (es una COPIA) |
| `payment-failed.avsc` | **payment-service** | `payment-failed` | lo **consume** (es una COPIA) |
| `charge-payment.avsc` | **payment-service** (quien RECIBE el comando) | `payment-commands` | lo **envía** el orquestador (es una COPIA) |
| `refund-payment.avsc` | **payment-service** (quien RECIBE el comando) | `payment-commands` | lo **envía** el orquestador (es una COPIA) — bloque 7d |
| `payment-refunded.avsc` | **payment-service** | `payment-refunded` | lo **consume** (es una COPIA) — bloque 7d |
| `reserve-stock.avsc` | **inventory-service** (quien RECIBE el comando) | `inventory-commands` | lo **envía** el orquestador (es una COPIA) |
| `release-stock.avsc` | **inventory-service** (quien RECIBE el comando) | `inventory-commands` | lo **envía** el orquestador (es una COPIA) |
| `stock-reserved.avsc` | **inventory-service** | `inventory-events` | lo **consume** (es una COPIA) |
| `stock-rejected.avsc` | **inventory-service** | `inventory-events` | lo **consume** (es una COPIA) |
| `stock-released.avsc` | **inventory-service** | `inventory-events` | lo **consume** (es una COPIA) |

- El dueño de un **evento** es quien lo publica; el dueño de un **comando** es quien lo recibe
  (como el servidor de un API REST publica su API). Aunque order-service ENVÍA los comandos, no es su dueño.

- Las **copias** no se editan aquí: el cambio se hace primero en el servicio dueño y luego se copia aquí.
- Los **originales** se editan aquí, y después se copian a los servicios que los consumen.
  Hoy nadie consume `OrderCreated`: Pagos dejó de hacerlo en el bloque 6d (ahora obedece `ChargePayment`).
  El evento se sigue publicando: es un HECHO del negocio, útil para futuros oyentes (Notificaciones, Analítica...).
- Quien garantiza que la copia y el original son compatibles es el **Schema Registry** (regla FULL).
- Quarkus genera las clases Java desde estos archivos (ver las opciones `avro.codegen.*` en el `pom.xml`).
