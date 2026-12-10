# payment-service

Cobra los pedidos y devuelve el dinero. El cobro está **simulado**, y es **idempotente**: aunque la orden se repita, cobra una vez.

| | |
|---|---|
| **Escucha** | `payment-commands` (cobrar, reembolsar) |
| **Anuncia** | `payment-completed`, `payment-failed`, `payment-refunded` |
| **Tests** | 26 |

```powershell
mvn test          # los tests (con Docker encendido)
mvn quarkus:dev   # modo desarrollo
```
