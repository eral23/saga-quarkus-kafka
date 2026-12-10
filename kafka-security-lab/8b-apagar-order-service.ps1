# =====================================================================
# Paso 8b (bloque 7e-6b): ¿y si order-service está APAGADO justo cuando Pagos anuncia "ya devolví el dinero"?
# Ese anuncio (PaymentRefunded) lo leen DOS servicios, cada uno con su grupo (su pósit):
#   - notification-service -> manda el correo al cliente
#   - order-service        -> cierra la página del libro de devoluciones (PENDING -> DONE)
# La pregunta: si uno está apagado, ¿el otro hace igual su trabajo?
#
# Para que Order esté apagado EXACTAMENTE en ese momento (si no, hay un margen de ~1 s), preparamos la escena:
#   Acto 1) Pagos apagado. Rosa compra y el sereno se rinde      -> REJECTED.
#   Acto 2) Order apagado, Pagos encendido: cobra TARDE.            Su "cobrado" espera a Order en Kafka.
#   Acto 3) Pagos apagado, Order encendido: lee el "cobrado"     -> ordena "reembolsa". Espera a Pagos en Kafka.
#   Acto 4) Order APAGADO, Pagos encendido: devuelve el dinero   -> ¿sale el correo?    <- EL EXPERIMENTO
#   Acto 5) Order encendido otra vez                             -> ¿se pone al día?
# Aquí se puede hacer porque las bases de datos del laboratorio viven aparte: apagar un servicio NO borra la suya
# (en dev mode sí se borraría, y Order perdería su libro). Dura unos 4-5 minutos.
# =====================================================================
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\scripts\lab.ps1"

$running = Get-LabPids
foreach ($name in 'order-service', 'payment-service', 'inventory-service', 'notification-service') {
    if (-not $running.Contains($name)) { throw "$name no está en marcha. Ejecuta antes los pasos 1 a 5." }
}
$services = @{}
foreach ($svc in Get-LabServices) { $services[$svc.Name] = $svc }
$api = 'http://localhost:8080/api/v1/orders'

# "Los papeles" de cada servicio: lo que dice SU base de datos (y la bandeja de Mailpit), no lo que dice su log.
function Show-Papers {
    $on = if ((Get-LabPids).Contains('order-service')) { 'encendido' } else { 'APAGADO' }
    $book = "$(docker exec lab-orders-db psql -U orders -d orders -tA -c "SELECT status FROM order_refunds WHERE order_id = '$id';")"
    $receipt = "$(docker exec lab-payments-db psql -U payments -d payments -tA -c "SELECT status FROM payments WHERE order_id = '$id';")"
    if (-not $book) { $book = '(sin pagina)' }
    if (-not $receipt) { $receipt = '(sin recibo)' }
    Write-Host ("   {0}  order-service: {1,-9} | libro de Order: {2,-12} | recibo de Pagos: {3,-12} | correos a Rosa: {4}" -f
        (Get-Date -Format HH:mm:ss), $on, $book, $receipt, @(Get-MailsTo $to).Count) -ForegroundColor Green
}

Write-Step "Acto 1) Pagos apagado. Rosa compra, y el sereno se rinde (unos 90 s)"
Wait-LabGroupsStable @('order-service', 'inventory-service', 'notification-service')
Stop-LabService 'payment-service'
$rosa = New-LabCustomer 'rosa'      # una Rosa nueva, con su pase (mejora 2, el login)
$to = "cliente-$($rosa.Id)@example.com"
$body = @{ currency = 'PEN'
           items = @(@{ productId = 'SKU-1001'; quantity = 2; unitPrice = 49.90 }) } | ConvertTo-Json -Depth 5
$id = (Invoke-RestMethod -Method Post -Uri $api -Headers $rosa.Headers -ContentType 'application/json' -Body $body).id
Write-Host "   Pedido de Rosa: $id"
$deadline = (Get-Date).AddSeconds(180)
do { Start-Sleep -Seconds 5; $status = (Invoke-RestMethod -Uri "$api/$id" -Headers $rosa.Headers).status } while ($status -eq 'PENDING' -and (Get-Date) -lt $deadline)
if ($status -ne 'REJECTED') { throw "Esperaba REJECTED y el pedido está en $status" }
Write-Host "   El pedido quedó $status"
Show-Papers

Write-Step "Acto 2) Apagamos Order y encendemos Pagos: cobra TARDE (su 'cobrado' espera a Order en Kafka)"
Stop-LabService 'order-service'
Start-LabService $services['payment-service']
Wait-LabLog 'payment-service' "type=PaymentCompleted key=$id"
Start-Sleep -Seconds 3      # que termine de contestar a los "cobra" repetidos
Show-Papers

Write-Step "Acto 3) Apagamos Pagos y encendemos Order: lee el 'cobrado' tardío y ordena 'reembolsa' (espera a Pagos en Kafka)"
Stop-LabService 'payment-service'
Start-LabService $services['order-service']
Wait-LabLog 'order-service' "type=RefundPayment key=$id"
Show-Papers

Write-Step "Acto 4) EL EXPERIMENTO: apagamos Order, encendemos Pagos y esperamos... ¿sale el correo SIN Order?"
Stop-LabService 'order-service'
Start-LabService $services['payment-service']
for ($i = 0; $i -lt 60 -and @(Get-MailsTo $to).Count -eq 0; $i++) { Start-Sleep -Seconds 2 }
Show-Papers
if (@(Get-MailsTo $to).Count -eq 0) { throw "El correo no llegó. Mira logs\notification-service.log" }

Write-Step "Acto 5) Encendemos Order: ¿se pone al día?"
Start-LabService $services['order-service']
for ($i = 0; $i -lt 60; $i++) {
    $book = "$(docker exec lab-orders-db psql -U orders -d orders -tA -c "SELECT status FROM order_refunds WHERE order_id = '$id';")"
    if ($book -eq 'DONE') { break }
    Start-Sleep -Seconds 2
}
Start-Sleep -Seconds 10     # por si llega algún repetido: ¿sale otro correo?
Show-Papers
if ($book -ne 'DONE') { throw "El reembolso sigue en '$book'. Mira logs\order-service.log" }

Write-Step "Lo que escribió cada lector al leer el MISMO anuncio (mira las horas)"
$eid = [regex]::Escape($id)
foreach ($src in @(@{ S = 'notification'; P = "(Refund email sent|Refund email already sent).*orderId=$eid" },
                   @{ S = 'order';        P = "Refund PENDING -> DONE.*orderId=$eid" })) {
    foreach ($hit in Select-String -LiteralPath (Join-Path $LabRoot "logs\$($src.S)-service.log") -Pattern $src.P) {
        $time = ($hit.Line -split ' ')[1]
        $msg = ($hit.Line -replace '^\S+ \S+ +\S+ +\[[^\]]*\] \([^)]*\) ', '') -replace ' ?(orderId|paymentId|eventId)=[0-9a-f-]{36}:?', ''
        Write-Host ("   {0}  [{1,-12}] {2}" -f $time, $src.S, $msg)
    }
}
