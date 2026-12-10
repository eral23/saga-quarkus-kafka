# inventory-service

Aparta el stock de un pedido, y lo libera si la compra no sale adelante. Solo obedece las órdenes de `order-service`.

| | |
|---|---|
| **Escucha** | `inventory-commands` (reservar, liberar) |
| **Anuncia** | `inventory-events` (reservado, rechazado, liberado) |
| **Tests** | 26 |

```powershell
mvn test          # los tests (con Docker encendido)
mvn quarkus:dev   # modo desarrollo
```
