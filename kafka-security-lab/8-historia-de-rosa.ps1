# =====================================================================
# Paso 8 (bloque 7e): la HISTORIA DE ROSA en la "mini-producción". Un cobro que llega TARDE.
#   1) Apagamos SOLO Pagos (los otros tres servicios siguen en marcha).
#   2) Rosa compra. Inventario aparta el producto; Ana ordena "cobra"... y nadie contesta.
#   3) El sereno pregunta otra vez (3 veces) y se RINDE: devuelve el stock -> el pedido queda REJECTED.
#   4) Encendemos Pagos: encuentra los 4 "cobra" esperando en Kafka -> cobra UNA vez y repite la respuesta 3.
#   5) Ana recibe un "cobrado" TARDÍO -> ordena "reembolsa" -> Pagos devuelve el dinero -> "ya devolví".
#   6) notification-service manda el correo -> llega a Mailpit (http://localhost:8025).
# Con las velas del lab (paso 5: timeout 20 s, ronda cada 2 s) la historia dura unos 2 minutos.
# Se puede repetir: cada vez es una "Rosa" nueva (otro cliente, otro pedido, otro correo).
# =====================================================================
# -SinMailpit: no busca el correo en Mailpit; le basta con que notification-service diga que SALIÓ (lo usa el paso 8c).
param([switch]$SinMailpit)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\scripts\lab.ps1"

$running = Get-LabPids
foreach ($name in 'order-service', 'payment-service', 'inventory-service', 'notification-service') {
    if (-not $running.Contains($name)) {
        throw "$name no está en marcha. Ejecuta antes los pasos 1 a 5 (si ya lo estaban: .\9-apagar.ps1 -SoloServicios y otra vez .\5-arrancar-servicios.ps1 -SinCompilar)."
    }
}
$api = 'http://localhost:8080/api/v1/orders'

# El sereno no distingue "lento" de "muerto": si un grupo se está reorganizando, los mensajes esperan y el sereno
# (velas de 20 s) podría rendirse ANTES de tiempo. Así que primero comprobamos que los grupos están listos.
Write-Step "0) ¿Están listos los grupos de Kafka de los servicios que seguirán encendidos?"
Wait-LabGroupsStable @('order-service', 'inventory-service', 'notification-service')

Write-Step "1) Apagamos SOLO Pagos (payment-service). Los otros tres siguen en marcha"
Stop-LabService 'payment-service'

Write-Step "2) Rosa entra con su pase y compra: SKU-1001 x2 a 49.90 PEN"
$rosa = New-LabCustomer 'rosa'               # una Rosa nueva cada vez, dada de alta en la recepción (Keycloak)
$customerId = $rosa.Id                       # su número de cliente: su correo será cliente-<id>@example.com
$body = @{
    currency = 'PEN'                         # sin customerId: quién compra lo dice el pase
    items    = @(@{ productId = 'SKU-1001'; quantity = 2; unitPrice = 49.90 })
} | ConvertTo-Json -Depth 5
$order = Invoke-RestMethod -Method Post -Uri $api -Headers $rosa.Headers -ContentType 'application/json' -Body $body
$started = Get-Date
Write-Host "   Pedido de Rosa: $($order.id)  total=$($order.totalAmount) $($order.currency)  estado=$($order.status)" -ForegroundColor Green

Write-Step "3) Pagos no contesta: esperando a que el sereno se rinda (unos 80-90 s)"
do {
    Start-Sleep -Seconds 5
    $status = (Invoke-RestMethod -Uri "$api/$($order.id)" -Headers $rosa.Headers).status
    Write-Host ("   {0}  +{1,3} s  {2}" -f (Get-Date -Format HH:mm:ss), [int]((Get-Date) - $started).TotalSeconds, $status)
} while ($status -eq 'PENDING' -and ((Get-Date) - $started).TotalSeconds -lt 180)
if ($status -ne 'REJECTED') { throw "Esperaba REJECTED y el pedido está en $status. Mira logs\order-service.log" }

Write-Step "4) Encendemos Pagos: encontrará los 'cobra' esperando en Kafka"
Start-LabService (Get-LabServices | Where-Object { $_.Name -eq 'payment-service' })
Wait-LabGroupsStable @('payment-service')

Write-Step "5-6) Esperando el reembolso... y el correo"
if ($SinMailpit) {
    Wait-LabLog 'notification-service' "Refund email sent.*orderId=$([regex]::Escape($order.id))" 120 'sending the record to a dead letter topic'
    Write-Host "   notification-service dice que el correo SALIÓ, a los $([int]((Get-Date) - $started).TotalSeconds) s del pedido" -ForegroundColor Green
} else {
    $to = "cliente-$customerId@example.com"
    $mail = $null
    for ($i = 0; $i -lt 60 -and -not $mail; $i++) {
        Start-Sleep -Seconds 2
        $mail = Get-MailsTo $to | Select-Object -First 1
    }
    if (-not $mail) { throw "No llegó el correo a Mailpit. Mira logs\notification-service.log y logs\order-service.log" }
    $full = Get-Mailpit "/message/$($mail.ID)"
    Write-Host "   Correo en Mailpit, a los $([int]((Get-Date) - $started).TotalSeconds) s del pedido:" -ForegroundColor Green
    Write-Host "      De:      $($full.From.Address)"
    Write-Host "      Para:    $((@($full.To) | ForEach-Object { $_.Address }) -join ', ')"
    Write-Host "      Asunto:  $($full.Subject)"
    $full.Text.TrimEnd() -split "`r?`n" | ForEach-Object { "      | $_" }
}

Write-Step "El viaje del pedido de Rosa, según los logs de los CUATRO servicios (en orden de tiempo)"
$id = [regex]::Escape($order.id)
$sources = @(
    @{ Service = 'order';        Log = 'order-service.log';        Pattern = "(Saga |Order |Late payment|Refund ).*orderId=$id" },
    @{ Service = 'inventory';    Log = 'inventory-service.log';    Pattern = "Reservation .*orderId=$id" },
    # payment-service.log es el de DESPUÉS de encenderlo otra vez (el de antes quedó en payment-service.anterior.log).
    @{ Service = 'payment';      Log = 'payment-service.log';      Pattern = "(Payment (completed|refunded)|already charged).*orderId=$id" },
    @{ Service = 'notification'; Log = 'notification-service.log'; Pattern = "Refund email sent.*orderId=$id" }
)
$lines = foreach ($src in $sources) {
    $log = Join-Path $LabRoot "logs\$($src.Log)"
    foreach ($hit in Select-String -LiteralPath $log -Pattern $src.Pattern) {
        $time = ($hit.Line -split ' ')[1]
        # "2026-12-09 04:47:23,251 INFO  [cat] (hilo) mensaje" -> "mensaje" (sin los ids largos)
        $msg = ($hit.Line -replace '^\S+ \S+ +\S+ +\[[^\]]*\] \([^)]*\) ', '') -replace ' ?(orderId|paymentId|customerId)=[0-9a-f-]{36}', '' -replace ' lines=\[.*\]', ''
        [pscustomobject]@{ Time = $time; Service = $src.Service; Message = $msg }
    }
}
foreach ($l in ($lines | Sort-Object Time)) { Write-Host ("   {0}  [{1,-12}] {2}" -f $l.Time, $l.Service, $l.Message) }

Write-Step "Compruébalo tú (sin creerte este script)"
Write-Host "   - La bandeja de Mailpit en el navegador: http://localhost:8025"
Write-Host "   - Los papeles de cada servicio, en SU base de datos:"
Write-Host "     docker exec lab-orders-db psql -U orders -d orders -c `"SELECT o.status AS pedido, s.step AS saga, r.status AS reembolso FROM orders o JOIN order_sagas s ON s.order_id = o.id LEFT JOIN order_refunds r ON r.order_id = o.id WHERE o.id = '$($order.id)';`""
Write-Host "     docker exec lab-payments-db psql -U payments -d payments -c `"SELECT status, refunded_at FROM payments WHERE order_id = '$($order.id)';`""
Write-Host "     docker exec lab-notifications-db psql -U notifications -d notifications -c `"SELECT recipient, subject FROM sent_notifications WHERE order_id = '$($order.id)';`""
