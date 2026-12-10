# Contratos de mensajes de notification-service

| Archivo | Dueño | Topic | notification-service... |
|---|---|---|---|
| `payment-refunded.avsc` | **payment-service** | `payment-refunded` | lo **escucha** (es una COPIA) |

- Es una **copia**: los cambios se hacen primero en `payment-service/src/main/avro/` y después se copian aquí.
- El dueño de un **evento** es quien lo publica (payment-service).
- Quien garantiza que la copia y el original son compatibles es el **Schema Registry** (regla FULL).
- Quarkus genera las clases Java desde estos archivos (ver las opciones `avro.codegen.*` en el `pom.xml`).
