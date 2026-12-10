# =====================================================================
# Paso 7: los ataques 😈 (o despistes). Cada uno debería FALLAR: eso significa que la seguridad funciona.
#   1) Contraseña equivocada                    -> la autenticación (SASL) lo para
#   2) Un truststore que no confía en nuestra CA -> el cifrado (TLS) detecta al "impostor"
#   3) payment-service intenta PUBLICAR pedidos  -> la autorización (ACLs) lo para
#   4) payment-service intenta LEER su DLQ       -> la autorización (ACLs) lo para (¡solo puede escribir!)
#   5) order-service intenta INVENTARSE un pago  -> la autorización (ACLs) lo para (Módulo 4: solo Pagos anuncia cobros)
#   6) inventory-service intenta ORDENAR un cobro -> la autorización (ACLs) lo para (bloque 6f: solo Ana da órdenes)
#   7) notification-service intenta INVENTARSE un reembolso -> la autorización (ACLs) lo para (bloque 7e: solo Pagos los anuncia)
# =====================================================================
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\scripts\lab.ps1"

$labEnv = Get-LabEnv
$bin = '/opt/kafka/bin'
$paymentPw = $labEnv['PAYMENT_SERVICE_KAFKA_PASSWORD']
$orderPw = $labEnv['ORDER_SERVICE_KAFKA_PASSWORD']
$inventoryPw = $labEnv['INVENTORY_SERVICE_KAFKA_PASSWORD']
$notificationPw = $labEnv['NOTIFICATION_SERVICE_KAFKA_PASSWORD']

function Show-Result([string]$title, [string[]]$output, [string]$expected) {
    $hit = $output | Where-Object { $_ -match $expected } | Select-Object -First 1
    if ($hit) {
        Write-Host "   BLOQUEADO ✅  Kafka respondió:" -ForegroundColor Green
        Write-Host "      $($hit.Trim())"
    } else {
        Write-Host "   ⚠️  No salió el error esperado ('$expected'). Salida:" -ForegroundColor Yellow
        $output | Select-Object -Last 8 | ForEach-Object { "      $_" }
    }
}

Write-Step "Ataque 1: alguien prueba con la contraseña equivocada de payment-service"
$out = Invoke-KafkaCli -User 'payment-service' -Password 'adivinando-123' -Arguments @(
    "$bin/kafka-topics.sh", '--bootstrap-server', 'localhost:9093', '--command-config', '/tmp/client.properties', '--list')
Show-Result 'contraseña' $out 'Authentication failed'

Write-Step "Ataque 2: un cliente con un truststore que NO confía en nuestra CA (¿será Kafka un impostor?)"
$out = Invoke-KafkaCli -User 'payment-service' -Password $paymentPw -Truststore '/lab/certs/impostor-truststore.p12' -Arguments @(
    "$bin/kafka-topics.sh", '--bootstrap-server', 'localhost:9093', '--command-config', '/tmp/client.properties', '--list')
Show-Result 'tls' $out 'SSL handshake failed|PKIX path building failed'

Write-Step "Ataque 3: con la contraseña REAL de payment-service, alguien intenta publicar un pedido falso"
$out = Invoke-KafkaCli -User 'payment-service' -Password $paymentPw -Stdin 'pedido-falso' -Arguments @(
    "$bin/kafka-console-producer.sh", '--bootstrap-server', 'localhost:9093', '--producer.config', '/tmp/client.properties',
    '--topic', 'order-created')
Show-Result 'acl-escribir' $out 'Not authorized to access topics|TopicAuthorizationException'

Write-Step "Ataque 4: con la contraseña REAL de payment-service, alguien intenta LEER la DLQ"
$out = Invoke-KafkaCli -User 'payment-service' -Password $paymentPw -Arguments @(
    "$bin/kafka-console-consumer.sh", '--bootstrap-server', 'localhost:9093', '--consumer.config', '/tmp/client.properties',
    '--topic', 'payment-commands-payment-dlq', '--group', 'payment-service', '--from-beginning', '--timeout-ms', '10000')
Show-Result 'acl-leer' $out 'Not authorized to access topics|TopicAuthorizationException'

Write-Step "Ataque 5: con la contraseña REAL de order-service, alguien intenta anunciar un pago falso (pedido aprobado sin pagar)"
$out = Invoke-KafkaCli -User 'order-service' -Password $orderPw -Stdin 'pago-falso' -Arguments @(
    "$bin/kafka-console-producer.sh", '--bootstrap-server', 'localhost:9093', '--producer.config', '/tmp/client.properties',
    '--topic', 'payment-completed')
Show-Result 'acl-saga' $out 'Not authorized to access topics|TopicAuthorizationException'

Write-Step "Ataque 6: con la contraseña REAL de inventory-service, alguien intenta ORDENAR un cobro (solo Ana da órdenes)"
$out = Invoke-KafkaCli -User 'inventory-service' -Password $inventoryPw -Stdin 'cobro-falso' -Arguments @(
    "$bin/kafka-console-producer.sh", '--bootstrap-server', 'localhost:9093', '--producer.config', '/tmp/client.properties',
    '--topic', 'payment-commands')
Show-Result 'acl-ordenes' $out 'Not authorized to access topics|TopicAuthorizationException'

# notification-service puede LEER payment-refunded (es su trabajo), pero NO escribir en él. Si pudiera, quien le
# robara la contraseña mandaría correos falsos de "te hemos devuelto el dinero" a los clientes: este servicio se
# cree cualquier PaymentRefunded que lea.
Write-Step "Ataque 7: con la contraseña REAL de notification-service, alguien intenta inventarse un reembolso (correos falsos)"
$out = Invoke-KafkaCli -User 'notification-service' -Password $notificationPw -Stdin 'reembolso-falso' -Arguments @(
    "$bin/kafka-console-producer.sh", '--bootstrap-server', 'localhost:9093', '--producer.config', '/tmp/client.properties',
    '--topic', 'payment-refunded')
Show-Result 'acl-reembolsos' $out 'Not authorized to access topics|TopicAuthorizationException'
