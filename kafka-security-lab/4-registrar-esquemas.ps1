# =====================================================================
# Paso 4: lo que haría el PIPELINE DE CI (en producción, los servicios NO registran esquemas):
#   a) registrar cada contrato, leído SIEMPRE del repo de su DUEÑO (nunca de una copia):
#        OrderCreated                                  <- order-service
#        PaymentCompleted, PaymentFailed, ChargePayment <- payment-service
#        ReserveStock, ReleaseStock,
#        StockReserved, StockRejected, StockReleased   <- inventory-service   (bloque 6f)
#        RefundPayment, PaymentRefunded                <- payment-service     (bloque 7e, los reembolsos)
#   b) activar la regla de compatibilidad FULL (la que elegimos en el Bloque 4)
#   c) demostrar la regla con cambios de prueba ("dryRun": se comprueban pero NO se guardan)
#
# EL NOMBRE IMPORTA: los servicios (con auto-register=false) BUSCAN el contrato con el mismo nombre que
# usa su serializador. Si el CI lo registra con otro nombre, el envío falla y el cartero del Outbox se
# queda atascado en esa nota (bloqueo en cabeza de fila). Hay dos "estrategias de nombres":
#   - TopicIdStrategy (la de siempre)    -> grupo "default",   nombre "<topic>-value"
#                                          (topics con UN solo tipo: order-created, payment-completed...)
#   - TopicRecordIdStrategy (bloque 6b)  -> grupo = namespace, nombre "<topic>-<Tipo>"
#                                          (topics con VARIOS tipos: inventory-commands, inventory-events,
#                                           payment-commands)
# =====================================================================
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\scripts\lab.ps1"

$registry = $LabRegistry

# Llama a la API REST de Apicurio con curl.exe (incluido en Windows 10/11).
# (Invoke-WebRequest de Windows PowerShell 5.1 se queda colgado con estos POST.)
function Invoke-Registry([string]$method, [string]$uri, $body) {
    $tmp = [IO.Path]::GetTempFileName()
    try {
        [IO.File]::WriteAllText($tmp, ($body | ConvertTo-Json -Depth 10 -Compress), (New-Object Text.UTF8Encoding($false)))
        $out = (& curl.exe -s -m 30 -X $method -H 'Content-Type: application/json' --data-binary "@$tmp" -w "`n%{http_code}" $uri) -join "`n"
    } finally {
        Remove-Item -LiteralPath $tmp -Force
    }
    $cut = $out.LastIndexOf("`n")
    return @{ Status = [int]$out.Substring($cut + 1); Body = $out.Substring(0, [Math]::Max(0, $cut)) }
}

# La lista de contratos (y cómo se calcula el nombre de cada ficha) vive en scripts\lab.ps1: Get-LabArtifacts.
# El paso 5 usa LA MISMA lista para comprobar, antes de arrancar los servicios, que este paso se ejecutó.
$registered = 0
foreach ($a in Get-LabArtifacts) {
    $base = "$registry/groups/$($a.Group)/artifacts"
    Write-Step "a) $($a.Group) / $($a.Id)  (versión 1, desde $($a.Source))"
    $r = Invoke-Registry 'POST' "$base`?ifExists=FIND_OR_CREATE_VERSION" @{
        artifactId   = $a.Id
        artifactType = 'AVRO'
        firstVersion = @{ content = @{ content = $a.Schema; contentType = 'application/json' } }
    }
    if ($r.Status -ge 300) { throw "No se pudo registrar $($a.Id): HTTP $($r.Status) $($r.Body)" }

    $r = Invoke-Registry 'POST' "$base/$($a.Id)/rules" @{ ruleType = 'COMPATIBILITY'; config = 'FULL' }
    if ($r.Status -eq 409) { Write-Host "   registrado; la regla FULL ya estaba activada" }
    elseif ($r.Status -ge 300) { throw "No se pudo activar la regla en $($a.Id): $($r.Body)" }
    else { Write-Host "   registrado + regla FULL activada" }
    $registered++
}

Write-Step "c) Probando la regla FULL (dryRun = solo se comprueban, NO se guardan)"
function Test-Change([string]$label, [string]$group, [string]$artifactId, [string]$content, [bool]$expectAccepted) {
    $r = Invoke-Registry 'POST' "$registry/groups/$group/artifacts/$artifactId/versions?dryRun=true" @{
        content = @{ content = $content; contentType = 'application/json' } }
    $accepted = $r.Status -lt 400
    $verdict = if ($accepted) { 'aceptado' } else { 'RECHAZADO' }
    $color = if ($accepted -eq $expectAccepted) { if ($accepted) { 'Green' } else { 'Red' } } else { 'Yellow' }
    Write-Host ("   {0} HTTP {1} => {2}" -f $label.PadRight(58, '.'), $r.Status, $verdict) -ForegroundColor $color
}

$orderCreated = Read-Contract 'order-service\src\main\avro\order-created.avsc'
Test-Change 'Renombrar totalAmount -> total (order-created) ' 'default' 'order-created-value' `
    $orderCreated.Replace('"name": "totalAmount"', '"name": "total"') $false
Test-Change 'Añadir couponCode con default null (order-created) ' 'default' 'order-created-value' `
    $orderCreated.Replace('"name": "lines",', '"name": "couponCode", "type": ["null", "string"], "default": null }, { "name": "lines",') $true

# Módulo 4, bloque 3: un motivo de rechazo NUEVO. Gracias al "default": "UNKNOWN" del enum, es compatible
# en las dos direcciones (un Order Service antiguo leerá UNKNOWN). Sin ese default, FULL lo rechazaría.
$paymentFailed = Read-Contract 'payment-service\src\main\avro\payment-failed.avsc'
$symbols = '"symbols": ["UNKNOWN", "AMOUNT_LIMIT_EXCEEDED"]'
if (-not $paymentFailed.Contains($symbols)) { throw "No encuentro la lista de motivos en payment-failed.avsc: ¿ha cambiado el contrato?" }
Test-Change 'Añadir el motivo CARD_DECLINED al enum (payment-failed) ' 'default' 'payment-failed-value' `
    $paymentFailed.Replace($symbols, '"symbols": ["UNKNOWN", "AMOUNT_LIMIT_EXCEEDED", "CARD_DECLINED"]') $true

# Bloque 6f: ¿por qué UN contrato por TIPO y no uno por topic? Si inventory-commands tuviera un solo contrato,
# ReleaseStock tendría que ser "la versión 2" de ReserveStock... y FULL lo rechaza: son dos mensajes distintos.
$releaseStock = Read-Contract 'inventory-service\src\main\avro\release-stock.avsc'
Test-Change 'Meter ReleaseStock como versión 2 de ReserveStock ' 'com.acme.ecommerce.inventory.commands' `
    'inventory-commands-ReserveStock' $releaseStock $false

# Bloque 7e: Pagos "limpia" su contrato y quita customerId de PaymentRefunded... pero notification-service
# lo necesita para saber A QUIÉN escribir. Un lector antiguo esperaría el campo (sin default) y no lo encontraría:
# FULL lo rechaza. El registro protege a un lector que Pagos ni siquiera conoce.
$paymentRefunded = Read-Contract 'payment-service\src\main\avro\payment-refunded.avsc'
$withoutCustomer = $paymentRefunded -replace '(?s)\{\s*"name": "customerId".*?\},\s*', ''
if ($withoutCustomer -eq $paymentRefunded) { throw "No encuentro customerId en payment-refunded.avsc: ¿ha cambiado el contrato?" }
Test-Change 'Quitar customerId de PaymentRefunded (lo usa el correo) ' 'default' 'payment-refunded-value' `
    $withoutCustomer $false

Write-Host ""
Write-Host "Contratos registrados por este script: $registered" -ForegroundColor Green
$found = (Invoke-RestMethod -Uri "$registry/search/artifacts?limit=100").artifacts
$found | Sort-Object groupId, artifactId | ForEach-Object {
    $group = if ($_.groupId) { $_.groupId } else { 'default' }
    "   {0,-40} {1}" -f $group, $_.artifactId
}
