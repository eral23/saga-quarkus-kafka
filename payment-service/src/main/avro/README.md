# Contratos de mensajes de payment-service

| Archivo | Dueño | Topic | payment-service... |
|---|---|---|---|
| `charge-payment.avsc` | **payment-service** (quien RECIBE el comando) | `payment-commands` | lo **recibe** (es el ORIGINAL) |
| `payment-completed.avsc` | **payment-service** | `payment-completed` | lo **publica** (es el ORIGINAL) |
| `payment-failed.avsc` | **payment-service** | `payment-failed` | lo **publica** (es el ORIGINAL) |
| `refund-payment.avsc` | **payment-service** (quien RECIBE el comando) | `payment-commands` | lo **recibe** (es el ORIGINAL) — bloque 7d |
| `payment-refunded.avsc` | **payment-service** | `payment-refunded` | lo **publica** (es el ORIGINAL) — bloque 7d |

- El dueño de un **evento** es quien lo publica; el dueño de un **comando** es quien lo recibe
  (como el servidor de un API REST publica su API).

- Hoy Pagos no tiene **copias**: desde el bloque 6d ya no escucha `OrderCreated` (cobraría antes de reservar el stock),
  sino el comando `ChargePayment` del orquestador. La copia de `order-created.avsc` se borró.
- Los **originales** se editan aquí, y después se copian a los servicios que los consumen
  (hoy: `order-service/src/main/avro/`; desde el bloque 7d, `payment-refunded.avsc` también va a `notification-service`).
- Quien garantiza que la copia y el original son compatibles es el **Schema Registry** (regla FULL).
- Quarkus genera las clases Java desde estos archivos (ver las opciones `avro.codegen.*` en el `pom.xml`).
