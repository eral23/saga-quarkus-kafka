# 🧪 Laboratorio de seguridad de Kafka

Una **"mini-producción" en tu PC**: un Kafka con **cifrado (TLS)**, **usuarios (SASL/SCRAM)** y **permisos (ACLs)**,
donde los **cuatro servicios** (`order-service`, `inventory-service`, `payment-service` y `notification-service`) se
ejecutan **en modo producción** (perfil `prod`, sin Dev Services), con sus variables de entorno, como en un servidor real.

> Es un **simulador de vuelo** ✈️: practicas la seguridad y sus fallos sin ningún riesgo.

## Qué necesitas
- **Docker Desktop encendido**.
- **Java 21** y **Maven** (los mismos de siempre).
- Que **ningún servicio** esté en dev mode: el laboratorio usa el puerto 8080 (y el 8180 para Keycloak, y los 1025 y 8025 para Mailpit).

## Qué hay en esta carpeta

| Archivo | Para qué |
|---|---|
| `.env.example` | Contraseñas **inventadas** del laboratorio. El paso 1 lo copia como `.env` (que **nunca** va a Git). Si tu `.env` es de una versión anterior, los scripts le **añaden** las claves nuevas. |
| `docker-compose.yml` | Kafka protegido + Apicurio + **una base de datos por servicio** (4) + **Mailpit**, la oficina de correos de juguete + **Keycloak**, la recepción que reparte los pases (tokens) |
| `config/server.properties` | La configuración de seguridad de Kafka, comentada línea a línea |
| `config/keycloak/` | La tienda dentro de Keycloak (el *realm*): qué página puede pedir pases y cuánto duran |
| `scripts/` | Funciones de ayuda (no hace falta tocarlas) |
| `1-` … `8d-`, `9-` | Los pasos, en orden |

## Los pasos (abre PowerShell en esta carpeta)

```powershell
.\1-generar-certificados.ps1     # la CA, el "DNI" de Kafka y el truststore de los servicios
.\2-arrancar-infraestructura.ps1 # Kafka protegido, Apicurio, las 4 bases de datos, Mailpit y Keycloak
.\3-crear-usuarios-y-permisos.ps1# 4 usuarios, 14 topics y 33 ACLs (mínimo privilegio)
.\4-registrar-esquemas.ps1       # el "pipeline de CI": 22 contratos con la regla FULL
.\5-arrancar-servicios.ps1       # los cuatro servicios en modo producción + el stock inicial
.\6-crear-pedido.ps1             # la SAGA: pedidos A (APPROVED), B y C (REJECTED, C con compensación)
.\7-ataques.ps1                  # 10 ataques: todos deberían quedar BLOQUEADOS
.\8-historia-de-rosa.ps1         # un cobro que llega TARDE: reembolso + correo en Mailpit (~2 min)
.\8b-apagar-order-service.ps1    # ¿sale el correo con order-service apagado? (~4 min)
.\8c-correo-real.ps1 -Ensayo     # opcional: UN correo de verdad (-Ensayo: solo a Mailpit) (~3 min)
.\8d-simulacro-alarma.ps1        # ¿suena la alarma si un mensaje cae en una DLQ? (~1 min)
.\9-apagar.ps1                   # apaga todo (-SoloServicios / -BorrarTodo)
```

> Ejecuta los pasos **de uno en uno**, no en un bucle con `| Out-String`: el paso 5 deja los servicios en
> marcha y la tubería se quedaría esperando.
>
> Si Windows no te deja ejecutar scripts, usa una vez en esa ventana:
> `Set-ExecutionPolicy -Scope Process -ExecutionPolicy Bypass`

## Qué deberías ver

**Paso 3**: la tabla del mínimo privilegio, convertida en reglas reales de Kafka (33 ACLs):

| Usuario | Puede | Sobre | Para qué |
|---|---|---|---|
| `order-service` | WRITE | topic `order-created` | anunciar pedidos (un hecho público) |
| `order-service` | WRITE | topics `inventory-commands` y `payment-commands` | **dar las órdenes** de la saga: es el ÚNICO que puede |
| `order-service` | READ | topics `inventory-events`, `payment-completed`, `payment-failed` y `payment-refunded` | recibir las respuestas |
| `order-service` | READ | grupo `order-service` | llevar su propio offset |
| `order-service` | WRITE | `inventory-events-order-dlq`, `payment-completed-order-dlq`, `payment-failed-order-dlq`, `payment-refunded-order-dlq` | sus DLQs |
| `inventory-service` | READ | topic `inventory-commands` | recibir sus órdenes (reservar / devolver) |
| `inventory-service` | READ | grupo `inventory-service` | llevar su propio offset |
| `inventory-service` | WRITE | topic `inventory-events` | responder |
| `inventory-service` | WRITE | topic `inventory-commands-inventory-dlq` | su DLQ |
| `payment-service` | READ | topic `payment-commands` | recibir sus órdenes (cobrar) |
| `payment-service` | READ | grupo `payment-service` | llevar su propio offset |
| `payment-service` | WRITE | topics `payment-completed`, `payment-failed` y `payment-refunded` | anunciar el resultado del cobro o del reembolso: es el ÚNICO que puede |
| `payment-service` | WRITE | topic `payment-commands-payment-dlq` | su DLQ |
| `notification-service` | READ | topic `payment-refunded` | enterarse de los reembolsos |
| `notification-service` | READ | grupo `notification-service` | llevar su propio offset |
| `notification-service` | WRITE | topic `payment-refunded-notification-dlq` | su DLQ. **No publica nada más**: si le roban la contraseña, nadie puede inventarse reembolsos |
| `notification-service` | READ | las 7 DLQs y el grupo `dlq-alarm` | la **alarma**: avisar al equipo cuando un mensaje cae en una cesta |

> Desde el bloque 6d, Pagos **ya no** lee `order-created` (cobraría antes de que Inventario reservara):
> ese permiso y su DLQ (`order-created-payment-dlq`) **desaparecieron**. Mínimo privilegio también es *quitar*.

**Paso 4**: 22 contratos, cada uno leído del repo de **su dueño**, con el **nombre exacto** que buscará el serializador:

| Estrategia | Topics | Grupo | Nombre |
|---|---|---|---|
| `TopicIdStrategy` (un tipo por topic) | `order-created`, `payment-completed`, `payment-failed`, `payment-refunded` (+ DLQs) | `default` | `<topic>-value` |
| `TopicRecordIdStrategy` (varios tipos por topic) | `inventory-commands`, `inventory-events`, `payment-commands` (+ DLQs) | el `namespace` del contrato | `<topic>-<Tipo>` |

Y la regla FULL en acción:
```
Renombrar totalAmount -> total (order-created) ........... HTTP 409 => RECHAZADO
Añadir couponCode con default null (order-created) ....... HTTP 200 => aceptado
Añadir el motivo CARD_DECLINED al enum (payment-failed) .. HTTP 200 => aceptado
Meter ReleaseStock como versión 2 de ReserveStock ........ HTTP 409 => RECHAZADO   (por eso: un contrato por TIPO)
Quitar customerId de PaymentRefunded (lo usa el correo) .. HTTP 409 => RECHAZADO   (protege a notification-service)
```

**Paso 5**: antes de compilar nada, un **fail-fast**: comprueba que Apicurio responde y que el paso 4 registró
las **22** fichas (si no, se para con `Faltan N de 22 contratos ... Ejecuta primero .\4-registrar-esquemas.ps1`:
sin ellas, los pedidos se quedarían en PENDING). Después, los cuatro servicios en modo producción,
una **espera** a que sus grupos de Kafka estén listos, y el **stock inicial**. En dev lo carga Flyway desde `db/demo`,
pero `quarkus.flyway.locations` es una propiedad de **build**: el jar de producción no la trae. Aquí hacemos de
"operaciones" y ejecutamos el **mismo** `R__demo_stock.sql` del repo de Inventario con `psql`.

Dos cosas se configuran aquí **sin tocar el código**, solo con variables de entorno:
- **El correo:** `notification-service` entrega de verdad, por SMTP, a **Mailpit** (`QUARKUS_MAILER_MOCK=false`). Sin eso,
  el cartero está simulado: es el modo seguro.
- **El sereno:** con velas de demo (20 s / 2 s en vez de 15 min / 1 min), para no esperar.

**Paso 6**: la saga orquestada, cifrada y autenticada:
```
Pedido B -> REJECTED     (SKU-3003: pide 4, hay 3 -> nunca se cobra)
Pedido A -> APPROVED
Pedido C -> REJECTED     (6000 PEN > límite de 5000 -> se DEVUELVE el stock y después se rechaza)
```
…con el viaje de cada pedido sacado de los logs de los tres servicios y el estante final
(`SKU-1001 98`, `SKU-2002 50` con `version 2`: bajó y volvió).

> **El login:** para comprar hace falta un pase. Los scripts dan de alta un cliente nuevo en Keycloak
> (`New-LabCustomer`, en `scripts\lab.ps1`) y compran con su token. El mensaje ya no lleva `customerId`: lo dice el pase.

**Paso 7**: los diez ataques bloqueados. Los siete primeros, contra Kafka:

| Ataque | Capa que lo para | Respuesta de Kafka |
|---|---|---|
| Contraseña equivocada | 2. Autenticación (SASL) | `Authentication failed ... invalid credentials` |
| Truststore que no confía en nuestra CA | 1. Cifrado (TLS) | `SSL handshake failed` |
| Pagos publica un pedido falso | 3. Autorización (ACLs) | `Not authorized to access topics: [order-created]` |
| Pagos lee su DLQ | 3. Autorización (ACLs) | `Not authorized to access topics: [payment-commands-payment-dlq]` |
| Order Service se inventa un pago (aprobar sin pagar) | 3. Autorización (ACLs) | `Not authorized to access topics: [payment-completed]` |
| Inventario ordena un cobro (solo Ana da órdenes) | 3. Autorización (ACLs) | `Not authorized to access topics: [payment-commands]` |
| Notificaciones se inventa un reembolso (correos falsos) | 3. Autorización (ACLs) | `Not authorized to access topics: [payment-refunded]` |

Y los tres últimos, contra la API (el login):

| Ataque | Qué lo para | Respuesta de order-service |
|---|---|---|
| Entrar sin pase | Autenticación (`@Authenticated`) | `401` |
| Un pase falsificado (los datos de otro) | La firma del token | `401` |
| Beto, con su pase bueno, espía el pedido de Rosa | Autorización (`OrderService.getOrder`) | `404`: para él, ese pedido no existe |

**Paso 8**: la historia de Rosa, un cobro que llega **tarde**:
```
Pagos apagado -> Rosa compra -> el sereno pregunta 3 veces más y se RINDE  -> REJECTED (~95 s)
Pagos encendido -> encuentra 4 "cobra" en Kafka: cobra UNA vez             -> Order ordena "reembolsa"
Pagos devuelve el dinero -> Order cierra su libro (DONE) y sale el CORREO  -> míralo en http://localhost:8025
```

**Paso 8b**: ¿y si `order-service` está **apagado** cuando Pagos devuelve el dinero? El correo sale igual (cada lector
lleva su propio offset), y Order se pone al día al volver. El script enseña los "papeles", leídos de las bases de datos:
```
Acto 4)  order-service: APAGADO   | libro de Order: PENDING | recibo de Pagos: REFUNDED | correos a Rosa: 1
Acto 5)  order-service: encendido | libro de Order: DONE    | recibo de Pagos: REFUNDED | correos a Rosa: 1
```

**Paso 8c** (opcional): **un correo de verdad**. Prueba primero `-Ensayo`, que lo manda a Mailpit. Para el real, rellena en
tu `.env` (nunca en `.env.example`) estas claves, y al acabar **anula** la contraseña de aplicación en tu proveedor:

| Clave del `.env` | Qué es |
|---|---|
| `LAB_REAL_EMAIL` | Tu dirección: la que entra y firma |
| `LAB_REAL_EMAIL_APP_PASSWORD` | Una contraseña **de aplicación** (no la de tu correo) |
| `LAB_REAL_EMAIL_TO` | A quién se lo mandas. Vacía = a ti. Si es otra persona, **avísala antes** |
| `LAB_EMAIL_SUBJECT` | El asunto. Huecos opcionales: `{importe}` y `{pedido}` |

Un correo enviado **no se deshace**, así que hay dos candados: *todos los correos van a una sola dirección*, y la *lista
blanca* del mailer frena cualquier otra. Al terminar, `notification-service` vuelve **siempre** a Mailpit.

**Paso 8d**: un **simulacro** de la alarma. El administrador deja un mensaje de prueba en cada una de las 7 cestas (DLQ), y
`notification-service` tiene que mandar un correo al equipo (`equipo@example.com`, en Mailpit) por cada una. Si falta alguno,
la alarma está ciega en esa cesta: casi siempre, le falta un permiso.

## 🔍 Compruébalo tú mismo (sin creerte los scripts)
Los scripts imprimen mensajes, y un mensaje puede mentir. Estas pruebas miran la **evidencia directamente**,
con herramientas que no son los scripts del laboratorio. Ejecútalas con el laboratorio en marcha (después del paso 6).

**1. El cifrado (TLS)**: pregúntale a Kafka su certificado con `keytool` (del JDK) y compáralo con tu CA:
```powershell
. .\scripts\lab.ps1
& (Get-Keytool) -printcert -sslserver localhost:9093 | Select-String 'Owner|Issuer|SHA256:'   # Kafka: Owner CN=localhost, Issuer CN=Lab CA
& (Get-Keytool) -printcert -file certs\ca.crt | Select-String 'SHA256:'                        # la MISMA huella que el Lab CA de arriba
& (Get-Keytool) -printcert -sslserver localhost:8085                                           # Apicurio NO cifra: "No certificate"
```

**2. Usuarios y permisos**: qué topics **ve** cada tarjeta (y una contraseña mala):
```powershell
. .\scripts\lab.ps1; $e = Get-LabEnv
function Show-Topics($user, $pw) { Invoke-KafkaCli -User $user -Password $pw -Arguments @('/opt/kafka/bin/kafka-topics.sh',
    '--bootstrap-server','localhost:9093','--command-config','/tmp/client.properties','--list') | Where-Object { $_ -match '^[a-z_]' } }
Show-Topics 'inventory-service' $e['INVENTORY_SERVICE_KAFKA_PASSWORD']   # solo 3: inventory-commands, su DLQ, inventory-events
Show-Topics 'payment-service'   $e['PAYMENT_SERVICE_KAFKA_PASSWORD']     # solo 5
Show-Topics 'notification-service' $e['NOTIFICATION_SERVICE_KAFKA_PASSWORD'] # solo 8: payment-refunded y las 7 DLQs (la alarma)
Show-Topics 'admin'             $e['LAB_KAFKA_ADMIN_PASSWORD']           # todos
Invoke-KafkaCli -User 'inventory-service' -Password 'adivinando' -Arguments @('/opt/kafka/bin/kafka-topics.sh',
    '--bootstrap-server','localhost:9093','--command-config','/tmp/client.properties','--list') | Select-String 'Authentication failed'
```

**3. La prueba de control** (la más fuerte): cambia UNA cosa y comprueba que el resultado cambia.
```powershell
$acl = @('/opt/kafka/bin/kafka-acls.sh','--bootstrap-server','localhost:9093','--command-config','/tmp/client.properties')
$extra = @('--allow-principal','User:inventory-service','--operation','Read','--topic','payment-completed')
Invoke-KafkaCli -User admin -Password $e['LAB_KAFKA_ADMIN_PASSWORD'] -Arguments ($acl + '--add' + $extra) | Out-Null
Show-Topics 'inventory-service' $e['INVENTORY_SERVICE_KAFKA_PASSWORD']   # ahora aparece payment-completed
Invoke-KafkaCli -User admin -Password $e['LAB_KAFKA_ADMIN_PASSWORD'] -Arguments ($acl + '--remove' + '--force' + $extra) | Out-Null
Show-Topics 'inventory-service' $e['INVENTORY_SERVICE_KAFKA_PASSWORD']   # y desaparece otra vez
```

**4. Los contratos**: abre en el navegador
`http://localhost:8085/apis/registry/v3/search/artifacts?limit=100` (`"count":22`) y
`http://localhost:8085/apis/registry/v3/groups/com.acme.ecommerce.inventory.commands/artifacts/inventory-commands-ReserveStock/rules/COMPATIBILITY` (`FULL`).
¿Es de verdad el contrato del dueño? Compara las huellas:
```powershell
curl.exe -s "http://localhost:8085/apis/registry/v3/groups/com.acme.ecommerce.inventory.commands/artifacts/inventory-commands-ReserveStock/versions/1/content" -o "$env:TEMP\reg.avsc"
(Get-FileHash "$env:TEMP\reg.avsc").Hash -eq (Get-FileHash "..\inventory-service\src\main\avro\reserve-stock.avsc").Hash   # True
```

**5. La saga**: inventa un caso que nadie te enseñó, **predice** el resultado y compruébalo en las bases de datos.
Por ejemplo, en un laboratorio recién arrancado: `SKU-3003` x3 (hay 3) y después `SKU-3003` x1. Luego mira:
```powershell
docker exec lab-orders-db    psql -U orders    -d orders    -c "SELECT o.status, s.step, s.rejection_reason, s.version FROM orders o JOIN order_sagas s ON s.order_id = o.id ORDER BY o.created_at;"
docker exec lab-inventory-db psql -U inventory -d inventory -c "SELECT product_id, available, version FROM stock_items ORDER BY product_id;"
docker exec lab-payments-db  psql -U payments  -d payments  -c "SELECT amount, status, decline_reason FROM payments ORDER BY created_at;"
docker exec lab-notifications-db psql -U notifications -d notifications -c "SELECT recipient, subject, sent_at FROM sent_notifications ORDER BY sent_at;"
```

**6. ¿De verdad en modo producción?** `docker ps` solo muestra contenedores `lab-*` (ningún Dev Services), y los
logs dicen `Profile prod activated` y `Successfully logged in`.

## Experimentos extra (opcionales)
- **Subir el límite de Pagos SIN recompilar** (una "vela" 🕯️ que se lee al arrancar):
  ```powershell
  .\9-apagar.ps1 -SoloServicios
  $env:PAYMENT_MAX_AMOUNT_PER_PAYMENT = '10000'      # los servicios que arranques desde ESTA terminal la heredan
  .\5-arrancar-servicios.ps1 -SinCompilar
  .\6-crear-pedido.ps1                               # ahora el pedido C (6000 PEN) acaba APPROVED
  Remove-Item env:PAYMENT_MAX_AMOUNT_PER_PAYMENT     # ¡no olvides quitarla!
  ```
  Tras un reinicio, el paso 5 puede tardar **~30-45 s** más: los servicios anteriores se pararon de golpe, y Kafka
  espera a que caduquen sus "plazas" en los grupos antes de repartir las particiones a los nuevos. El script lo espera
  por ti: si no, el sereno (20 s) se rendiría con pedidos que solo van **lentos** (no distingue "lento" de "muerto").
- **Contraseña equivocada en un servicio:** cambia `ORDER_SERVICE_KAFKA_PASSWORD` en `.env`, reinicia
  (`.\9-apagar.ps1 -SoloServicios` y `.\5-arrancar-servicios.ps1 -SinCompilar`) y crea un pedido:
  el pedido **se crea** (201) pero el cartero del Outbox avisa de que no puede entregar. Vuelve a poner la
  contraseña buena, reinicia, y el evento pendiente **se entrega solo**. 📬
- **Logs:** `Get-Content -Wait .\logs\order-service.log` (o `inventory-service.log`, `payment-service.log`, `notification-service.log`).
  Si un servicio se reinició, su log anterior está en `<servicio>.anterior.log`.
- **El estante:** `docker exec lab-inventory-db psql -U inventory -d inventory -c "SELECT * FROM stock_items;"`

## Límites del laboratorio (honestidad ante todo)
- Kafka tiene **un solo nodo** (en producción hay varios, con réplicas).
- **Keycloak va en modo `start-dev`**: sin HTTPS y con sus datos dentro del contenedor. Además, los scripts piden el pase
  dando usuario y clave (*password grant*); una página de verdad llevaría al cliente a la pantalla de Keycloak.
- **Apicurio va sin login**: habría que conectarlo a Keycloak. Por eso las variables
  `APICURIO_TOKEN_ENDPOINT`, `APICURIO_CLIENT_ID` y `APICURIO_CLIENT_SECRET` se quedan sin definir.
- Kafka, Apicurio, las bases de datos y Mailpit guardan todo **dentro del contenedor**: `9-apagar.ps1` lo borra.
- **Las velas del sereno son de demo** (20 s). En producción serían 15 minutos.
- **Versiones con varios tipos por topic:** `artifact.version` se configura **por canal**, así que vale para
  todos los tipos del topic. Regla: los tipos de un mismo topic **suben de versión juntos** (CI registra la v2
  de los que no cambiaron con el **mismo** contenido; Apicurio lo acepta) y luego el canal pasa a `version=2`.
- Las **DLQs** no se ejercitan a propósito (la de `notification-service` sí se usa si falla el correo del paso 8c): para envenenar un topic de comandos habría que escribir en él, y solo
  `order-service` puede (¡las ACLs también protegen de eso!). Las DLQs están probadas en los tests de cada servicio.
