# Contratos de mensajes de notification-service

| Archivo | Dueño | Topic | notification-service... |
|---|---|---|---|
| `payment-refunded.avsc` | **payment-service** | `payment-refunded` | lo **escucha** (es una COPIA) — bloque 7d |

- ⚠️ **Es una COPIA. No la edites aquí.** El original está en `payment-service/src/main/avro/`.
  Si el contrato cambia, el dueño lo cambia allí y después se vuelve a copiar aquí, byte a byte
  (compruébalo con `Get-FileHash`: los dos archivos deben dar el mismo SHA-256).
- El dueño de un **evento** es quien lo publica (Pagos).
- Quien garantiza que la copia y el original son compatibles es el **Schema Registry** (regla FULL).
- Quarkus genera las clases Java desde estos archivos (ver las opciones `avro.codegen.*` en el `pom.xml`).
