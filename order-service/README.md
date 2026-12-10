# order-service

Recibe los pedidos y **dirige la saga**: ordena apartar el stock y cobrar, y si algo falla, deshace lo que ya se hizo.

| | |
|---|---|
| **API** | `/api/v1/orders`, descrita en [`openapi.yaml`](src/main/resources/META-INF/openapi.yaml). Pide un token de Keycloak |
| **Da órdenes por** | `inventory-commands`, `payment-commands` |
| **Escucha** | `inventory-events`, `payment-completed`, `payment-failed`, `payment-refunded` |
| **Anuncia** | `order-created` |
| **Tests** | 83 |

```powershell
mvn test          # los tests (con Docker encendido)
mvn quarkus:dev   # modo desarrollo, en http://localhost:8080
```

En modo desarrollo arranca también un Keycloak de usar y tirar, con los clientes `rosa` y `beto`. Para entrar:
```powershell
$ROSA = .\pase.ps1 rosa rosa
curl.exe -si -H "Authorization: Bearer $ROSA" http://localhost:8080/api/v1/orders
```
