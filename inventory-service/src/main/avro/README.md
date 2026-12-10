# Contratos de mensajes de inventory-service

inventory-service es **dueño de todos** estos contratos:
- de sus **comandos**, porque es quien los **recibe** (como el servidor de un API REST publica su API);
- de sus **eventos**, porque es quien los **publica**.

| Archivo | Tipo | Topic | inventory-service... |
|---|---|---|---|
| `reserve-stock.avsc` | comando | `inventory-commands` | lo **recibe** (es el ORIGINAL) |
| `release-stock.avsc` | comando (compensación) | `inventory-commands` | lo **recibe** (es el ORIGINAL) |
| `stock-reserved.avsc` | evento (respuesta) | `inventory-events` | lo **publica** (es el ORIGINAL) |
| `stock-rejected.avsc` | evento (respuesta) | `inventory-events` | lo **publica** (es el ORIGINAL) |
| `stock-released.avsc` | evento (respuesta) | `inventory-events` | lo **publica** (es el ORIGINAL) |

- **Varios tipos en un mismo topic**: los mensajes del MISMO pedido que necesitan orden entre sí
  (Reserve → Release, Reserved → Released) van en el mismo topic con key = `orderId`.
  En el Schema Registry, cada tipo tiene su propio contrato (`TopicRecordIdStrategy`):
  `<topic>-<Tipo>`, p. ej. `inventory-commands-ReserveStock`, y cada uno evoluciona con su propia regla FULL.
- Los **originales** se editan aquí, y después se copian a quien los usa (hoy: `order-service/src/main/avro/`,
  el orquestador de la saga).
- Quien garantiza que la copia y el original son compatibles es el **Schema Registry** (regla FULL).
- Quarkus genera las clases Java desde estos archivos (ver las opciones `avro.codegen.*` en el `pom.xml`).
