# notification-service

Manda los correos: avisa al **cliente** cuando se le devuelve el dinero, y al **equipo** cuando un mensaje cae en una DLQ.

| | |
|---|---|
| **Escucha** | `payment-refunded`, y todas las colas `*-dlq` (la alarma) |
| **Tests** | 15 |

```powershell
mvn test          # los tests (con Docker encendido)
mvn quarkus:dev   # modo desarrollo
```

En desarrollo los correos están **simulados**: se ven en el log, pero no salen.
