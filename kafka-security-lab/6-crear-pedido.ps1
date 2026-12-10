# =====================================================================
# Paso 6: la SAGA ORQUESTADA completa, cifrada y autenticada (modo producción: aquí no hay Swagger UI).
#   A) SKU-1001 x2            -> reservar ✅ -> cobrar ✅                        -> APPROVED
#   B) SKU-3003 x4 (hay 3)    -> reservar ❌                                     -> REJECTED (nunca se cobra)
#   C) SKU-2002 x3 a 2000     -> reservar ✅ -> cobrar ❌ -> DEVOLVER el stock ✅ -> REJECTED (compensación)
#      (el límite por pago es payment.max-amount-per-payment=5000)
# =====================================================================
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\scripts\lab.ps1"

# Para comprar hace falta un pase (mejora 2, el login): un cliente nuevo se da de alta en la recepción.
Write-Step "Un cliente entra en la tienda"
$cliente = New-LabCustomer 'cliente'
Write-Host "   $($cliente.User) ya tiene su pase" -ForegroundColor Green

function New-Order([string]$label, [string]$sku, [int]$qty, [decimal]$price) {
    $body = @{
        currency = 'PEN'      # sin customerId: quién compra lo dice el pase
        items    = @(@{ productId = $sku; quantity = $qty; unitPrice = $price })
    } | ConvertTo-Json -Depth 5
    $order = Invoke-RestMethod -Method Post -Uri 'http://localhost:8080/api/v1/orders' -Headers $cliente.Headers -ContentType 'application/json' -Body $body
    Write-Host "   $label creado: $($order.id)  $sku x$qty  total=$($order.totalAmount) $($order.currency)  estado=$($order.status)" -ForegroundColor Green
    return $order
}

Write-Step "POST /api/v1/orders (tres pedidos)"
$orders = [ordered]@{}
$a = New-Order 'Pedido A' 'SKU-1001' 2 49.90;  $orders[$a.id] = 'Pedido A'
$b = New-Order 'Pedido B' 'SKU-3003' 4 10.00;  $orders[$b.id] = 'Pedido B'
$c = New-Order 'Pedido C' 'SKU-2002' 3 2000;   $orders[$c.id] = 'Pedido C'

Write-Step "Esperando a que la saga termine (Order -> Inventario -> Pagos -> Order, todo por Kafka con SASL_SSL y ACLs)"
$pending = @{}
foreach ($id in $orders.Keys) { $pending[$id] = $orders[$id] }
for ($i = 0; $i -lt 40 -and $pending.Count -gt 0; $i++) {
    Start-Sleep -Seconds 1
    foreach ($id in @($pending.Keys)) {
        $status = (Invoke-RestMethod -Uri "http://localhost:8080/api/v1/orders/$id" -Headers $cliente.Headers).status
        if ($status -ne 'PENDING') {
            $color = if ($status -eq 'APPROVED') { 'Green' } else { 'Yellow' }
            Write-Host "   $($pending[$id]) -> $status (tras ~$($i + 1) s)" -ForegroundColor $color
            $pending.Remove($id)
        }
    }
}
foreach ($id in $pending.Keys) {
    Write-Host "   $($pending[$id]) $id sigue PENDING. Mira los logs en $LabRoot\logs" -ForegroundColor Red
}

Write-Step "El viaje de cada pedido, según los logs de los TRES servicios (en orden de tiempo)"
$ids = ($orders.Keys | ForEach-Object { [regex]::Escape($_) }) -join '|'
$patterns = @{
    'order-service'     = "Saga (started|\S+ -> \S+).*orderId=($ids)"
    'inventory-service' = "Reservation \S+.*orderId=($ids)"
    'payment-service'   = "Payment (completed|declined).*orderId=($ids)"
}
$lines = foreach ($svc in $patterns.Keys) {
    $log = Join-Path $LabRoot "logs\$svc.log"
    foreach ($hit in Select-String -LiteralPath $log -Pattern $patterns[$svc]) {
        $time = ($hit.Line -split ' ')[1]
        $id = [regex]::Match($hit.Line, "orderId=($ids)").Groups[1].Value
        # "2026-12-04 01:04:12,293 INFO  [cat] (hilo) mensaje" -> "mensaje" (sin ids largos)
        $msg = ($hit.Line -replace '^\S+ \S+ +\S+ +\[[^\]]*\] \([^)]*\) ', '') -replace ' ?(orderId|paymentId)=[0-9a-f-]{36}', '' -replace ' lines=\[.*\]', ''
        [pscustomobject]@{ Time = $time; Order = $orders[$id]; Service = $svc.Replace('-service', ''); Message = $msg }
    }
}
foreach ($group in ($lines | Sort-Object Time | Group-Object Order | Sort-Object Name)) {
    Write-Host "   $($group.Name):" -ForegroundColor Cyan
    foreach ($l in $group.Group) { Write-Host ("      {0}  [{1,-9}] {2}" -f $l.Time, $l.Service, $l.Message) }
}

Write-Step "El estante de Inventario ahora"
docker exec lab-inventory-db psql -U inventory -d inventory -c "SELECT product_id, available, version FROM stock_items ORDER BY product_id;" |
    ForEach-Object { "   $_" }
