# =====================================================================
# Paso 3: lo que haría el EQUIPO DE PLATAFORMA (con el usuario admin):
#   a) crear un usuario de Kafka por servicio (SCRAM-SHA-512)
#   b) crear los topics (las aplicaciones NO pueden crearlos: auto.create.topics.enable=false)
#   c) dar a cada servicio SOLO los permisos que necesita (mínimo privilegio)
#
# Módulo 4, bloque 6f: la saga ORQUESTADA. Ana (order-service) da las órdenes por inventory-commands y
# payment-commands; Inventario responde por inventory-events y Pagos por payment-completed / payment-failed.
# Pagos ya NO escucha order-created: solo cobra cuando el orquestador se lo ordena.
#
# Módulo 4, bloque 7e: los REEMBOLSOS. Si el cobro llega tarde (el sereno ya se rindió), Ana ordena
# "reembolsa" (RefundPayment, por payment-commands: los permisos de ese topic ya existían) y Pagos anuncia
# "ya devolví el dinero" en un topic NUEVO, payment-refunded. Lo leen DOS servicios, cada uno con su grupo:
# order-service (cierra su libro de devoluciones) y notification-service (el NUEVO: manda el correo al cliente).
# =====================================================================
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\scripts\lab.ps1"

$labEnv = Get-LabEnv
$adminPw = $labEnv['LAB_KAFKA_ADMIN_PASSWORD']
$bin = '/opt/kafka/bin'
$common = @('--bootstrap-server', 'localhost:9093', '--command-config', '/tmp/client.properties')

function Invoke-Admin([string[]]$toolArgs) {
    $out = Invoke-KafkaCli -User 'admin' -Password $adminPw -Arguments $toolArgs
    $out | Where-Object { $_ -and $_ -notmatch '^\s*$' } | ForEach-Object { "   $_" }
}

Write-Step "a) Usuarios de Kafka: uno por servicio"
foreach ($user in @(
        @{ Name = 'order-service';     Password = $labEnv['ORDER_SERVICE_KAFKA_PASSWORD'] },
        @{ Name = 'payment-service';   Password = $labEnv['PAYMENT_SERVICE_KAFKA_PASSWORD'] },
        @{ Name = 'inventory-service'; Password = $labEnv['INVENTORY_SERVICE_KAFKA_PASSWORD'] },
        @{ Name = 'notification-service'; Password = $labEnv['NOTIFICATION_SERVICE_KAFKA_PASSWORD'] })) {
    Invoke-Admin (@("$bin/kafka-configs.sh") + $common + @('--alter', '--entity-type', 'users', '--entity-name', $user.Name,
        '--add-config', "SCRAM-SHA-512=[password=$($user.Password)]"))
}

Write-Step "b) Topics"
foreach ($topic in @(
        # El hecho de negocio "se creó un pedido" (Módulo 3). Hoy nadie lo escucha, pero es un hecho público.
        @{ Name = 'order-created';                    Partitions = 3 },
        # Las ÓRDENES del orquestador (bloque 6): una bandeja de entrada por servicio que obedece.
        @{ Name = 'inventory-commands';               Partitions = 3 },
        @{ Name = 'payment-commands';                 Partitions = 3 },
        # Las RESPUESTAS al orquestador.
        @{ Name = 'inventory-events';                 Partitions = 3 },
        @{ Name = 'payment-completed';                Partitions = 3 },
        @{ Name = 'payment-failed';                   Partitions = 3 },
        # Bloque 7e: el anuncio "ya devolví el dinero" (key = orderId, como todos los de la saga).
        @{ Name = 'payment-refunded';                 Partitions = 3 },
        # Las DLQs: una por (topic que se lee + servicio que lo lee).
        @{ Name = 'inventory-commands-inventory-dlq'; Partitions = 1 },
        @{ Name = 'payment-commands-payment-dlq';     Partitions = 1 },
        @{ Name = 'inventory-events-order-dlq';       Partitions = 1 },
        @{ Name = 'payment-completed-order-dlq';      Partitions = 1 },
        @{ Name = 'payment-failed-order-dlq';         Partitions = 1 },
        # payment-refunded lo leen DOS servicios -> DOS DLQs (cada lector tiene la suya).
        @{ Name = 'payment-refunded-order-dlq';       Partitions = 1 },
        @{ Name = 'payment-refunded-notification-dlq'; Partitions = 1 })) {
    Invoke-Admin (@("$bin/kafka-topics.sh") + $common + @('--create', '--if-not-exists', '--topic', $topic.Name,
        '--partitions', "$($topic.Partitions)", '--replication-factor', '1'))
}

Write-Step "c) Permisos (ACLs) con mínimo privilegio"
function Add-Acl([string]$user, [string]$operation, [string]$resourceType, [string]$resource) {
    Invoke-Admin (@("$bin/kafka-acls.sh") + $common + @('--add', '--allow-principal', "User:$user",
        '--operation', $operation, "--$resourceType", $resource))
}
# order-service (Ana, la directora de orquesta):
#   - anuncia sus pedidos y DA LAS ÓRDENES (es el ÚNICO que puede escribir en los topics de comandos);
#   - lee las respuestas de Inventario y de Pagos con SU grupo, y escribe en SUS DLQs.
Add-Acl 'order-service' 'Write' 'topic' 'order-created'
Add-Acl 'order-service' 'Write' 'topic' 'inventory-commands'
Add-Acl 'order-service' 'Write' 'topic' 'payment-commands'
Add-Acl 'order-service' 'Read'  'topic' 'inventory-events'
Add-Acl 'order-service' 'Read'  'topic' 'payment-completed'
Add-Acl 'order-service' 'Read'  'topic' 'payment-failed'
Add-Acl 'order-service' 'Read'  'group' 'order-service'
Add-Acl 'order-service' 'Write' 'topic' 'inventory-events-order-dlq'
Add-Acl 'order-service' 'Write' 'topic' 'payment-completed-order-dlq'
Add-Acl 'order-service' 'Write' 'topic' 'payment-failed-order-dlq'
# Bloque 7e: Ana escucha "ya devolví el dinero" (para cerrar la página del libro de devoluciones: DONE)
# y tiene SU DLQ para ese topic. ("reembolsa" viaja por payment-commands: ese Write ya lo tenía.)
Add-Acl 'order-service' 'Read'  'topic' 'payment-refunded'
Add-Acl 'order-service' 'Write' 'topic' 'payment-refunded-order-dlq'
# payment-service: lee SUS órdenes (payment-commands) con SU grupo, anuncia el resultado y escribe en SU DLQ.
# (Ya NO tiene permiso para leer order-created: desde el bloque 6d no lo necesita. Mínimo privilegio.)
Add-Acl 'payment-service' 'Read'  'topic' 'payment-commands'
Add-Acl 'payment-service' 'Read'  'group' 'payment-service'
Add-Acl 'payment-service' 'Write' 'topic' 'payment-completed'
Add-Acl 'payment-service' 'Write' 'topic' 'payment-failed'
Add-Acl 'payment-service' 'Write' 'topic' 'payment-commands-payment-dlq'
# Bloque 7e: Pagos es el ÚNICO que anuncia reembolsos.
Add-Acl 'payment-service' 'Write' 'topic' 'payment-refunded'
# inventory-service (bloque 6f): lee SUS órdenes con SU grupo, responde y escribe en SU DLQ.
Add-Acl 'inventory-service' 'Read'  'topic' 'inventory-commands'
Add-Acl 'inventory-service' 'Read'  'group' 'inventory-service'
Add-Acl 'inventory-service' 'Write' 'topic' 'inventory-events'
Add-Acl 'inventory-service' 'Write' 'topic' 'inventory-commands-inventory-dlq'
# notification-service (bloque 7e): SOLO escucha. Lee payment-refunded con SU grupo y escribe en SU DLQ.
# NO puede publicar nada: si le roban la contraseña, no puede inventarse reembolsos ("te devolvimos...").
Add-Acl 'notification-service' 'Read'  'topic' 'payment-refunded'
Add-Acl 'notification-service' 'Read'  'group' 'notification-service'
Add-Acl 'notification-service' 'Write' 'topic' 'payment-refunded-notification-dlq'
# La ALARMA (mejora 3) también vive en notification-service: lee las cestas (DLQ) de TODOS, con su propio grupo.
foreach ($dlq in Get-LabDlqs) {
    Add-Acl 'notification-service' 'Read'  'topic' $dlq

}
Add-Acl 'notification-service' 'Read'  'group' 'dlq-alarm'

Write-Step "Resumen: los permisos que hay ahora en Kafka"
Invoke-Admin (@("$bin/kafka-acls.sh") + $common + @('--list'))
