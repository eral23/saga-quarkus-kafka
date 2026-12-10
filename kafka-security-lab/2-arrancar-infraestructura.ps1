# =====================================================================
# Paso 2: arranca la "mini-producción": Kafka protegido + Apicurio + 4 PostgreSQL (uno por servicio)
#         + Mailpit (bloque 7e: la oficina de correos de juguete) + Keycloak (mejora 2: la recepción que da los pases).
# =====================================================================
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\scripts\lab.ps1"

$null = Get-LabEnv   # crea el .env si todavía no existe
if (-not (Test-Path -LiteralPath (Join-Path $LabRoot 'certs\truststore.p12'))) {
    throw "Faltan los certificados: ejecuta primero .\1-generar-certificados.ps1"
}

Write-Step "Arrancando los contenedores (la primera vez descarga la imagen apache/kafka, ~400 MB)"
Push-Location $LabRoot
try {
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    docker compose up -d --quiet-pull 2>&1 | ForEach-Object { "   $_" }
    $ErrorActionPreference = $previous
} finally {
    Pop-Location
}

Write-Step "Esperando a que Kafka esté listo"
$ready = $false
for ($i = 0; $i -lt 90 -and -not $ready; $i++) {
    Start-Sleep -Seconds 2
    $logs = docker logs lab-kafka 2>&1 | Out-String
    $ready = $logs -match 'Kafka Server started'
    if ($logs -match 'ERROR.*(Exiting|FATAL)|Exception in thread "main"') { Write-Host $logs; throw "Kafka no pudo arrancar (mira el log de arriba)" }
}
if (-not $ready) { throw "Kafka no arrancó a tiempo. Mira: docker logs lab-kafka" }
Write-Host "   Kafka listo en localhost:9093 (SASL_SSL)" -ForegroundColor Green

Write-Step "Esperando a Apicurio"
$ready = $false
for ($i = 0; $i -lt 60 -and -not $ready; $i++) {
    try { Invoke-RestMethod -Uri 'http://localhost:8085/apis/registry/v3/system/info' -TimeoutSec 2 | Out-Null; $ready = $true } catch { Start-Sleep -Seconds 2 }
}
if (-not $ready) { throw "Apicurio no arrancó a tiempo. Mira: docker logs lab-apicurio" }
Write-Host "   Apicurio listo en http://localhost:8085" -ForegroundColor Green

Write-Step "Esperando a las bases de datos"
foreach ($db in @(@{ Container = 'lab-orders-db'; User = 'orders' }, @{ Container = 'lab-payments-db'; User = 'payments' },
                  @{ Container = 'lab-inventory-db'; User = 'inventory' }, @{ Container = 'lab-notifications-db'; User = 'notifications' })) {
    $ready = $false
    for ($i = 0; $i -lt 30 -and -not $ready; $i++) {
        docker exec $db.Container pg_isready -U $db.User 2>&1 | Out-Null
        $ready = ($LASTEXITCODE -eq 0)
        if (-not $ready) { Start-Sleep -Seconds 2 }
    }
    if (-not $ready) { throw "$($db.Container) no arrancó a tiempo" }
    Write-Host "   $($db.Container) lista" -ForegroundColor Green
}

Write-Step "Esperando a Mailpit (la oficina de correos de juguete)"
$ready = $false
for ($i = 0; $i -lt 30 -and -not $ready; $i++) {
    try { Invoke-RestMethod -Uri 'http://localhost:8025/api/v1/info' -TimeoutSec 2 | Out-Null; $ready = $true } catch { Start-Sleep -Seconds 2 }
}
if (-not $ready) { throw "Mailpit no arrancó a tiempo. Mira: docker logs lab-mailpit" }
Write-Host "   Mailpit listo: la bandeja de entrada está en http://localhost:8025" -ForegroundColor Green

Write-Step "Esperando a Keycloak (la recepción que reparte los pases)"
$ready = $false
for ($i = 0; $i -lt 60 -and -not $ready; $i++) {
    try { Invoke-RestMethod -Uri "$LabLogin/.well-known/openid-configuration" -TimeoutSec 2 | Out-Null; $ready = $true } catch { Start-Sleep -Seconds 2 }
}
if (-not $ready) { throw "Keycloak no arrancó a tiempo. Mira: docker logs lab-keycloak" }
Write-Host "   Keycloak listo en $LabKeycloak" -ForegroundColor Green

Write-Host ""
docker ps --filter "name=lab-" --format "table {{.Names}}\t{{.Image}}\t{{.Ports}}"
