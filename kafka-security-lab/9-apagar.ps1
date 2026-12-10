# =====================================================================
# Apaga el laboratorio.
#   .\9-apagar.ps1                 -> para los servicios y borra los contenedores (Kafka, Apicurio, BDs)
#   .\9-apagar.ps1 -SoloServicios  -> solo para los 4 servicios (order, payment, inventory, notification); la infraestructura sigue
#   .\9-apagar.ps1 -BorrarTodo     -> además borra los certificados y los logs (para empezar de cero)
# =====================================================================
param([switch]$SoloServicios, [switch]$BorrarTodo)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\scripts\lab.ps1"

$pidsFile = Get-LabPidsFile
Write-Step "Parando los servicios (order-service, payment-service, inventory-service, notification-service)"
if (Test-Path -LiteralPath $pidsFile) {
    # Cada línea es "<servicio> <PID>" (bloque 7e). El PID es la ÚLTIMA palabra: así también vale el formato
    # antiguo (solo el PID) si el laboratorio se arrancó con una versión anterior de los scripts.
    foreach ($line in Get-Content -LiteralPath $pidsFile) {
        $id = @("$line".Trim() -split '\s+')[-1]
        if ($id -match '^\d+$') { Stop-Process -Id ([int]$id) -Force -ErrorAction SilentlyContinue }
    }
    Remove-Item -LiteralPath $pidsFile -Force
    Write-Host "   Parados."
} else {
    Write-Host "   No estaban en marcha."
}
if ($SoloServicios) { return }

Write-Step "Borrando los contenedores del laboratorio (los datos estaban en memoria: se pierden)"
Push-Location $LabRoot
try {
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    docker compose down 2>&1 | ForEach-Object { "   $_" }
    $ErrorActionPreference = $previous
} finally {
    Pop-Location
}

if ($BorrarTodo) {
    Write-Step "Borrando certificados y logs"
    foreach ($dir in 'certs', 'logs') {
        $path = Join-Path $LabRoot $dir
        if (Test-Path -LiteralPath $path) {
            Get-ChildItem -LiteralPath $path -File | ForEach-Object { Remove-Item -LiteralPath $_.FullName -Force }
            Remove-Item -LiteralPath $path -Force
        }
    }
    Write-Host "   Hecho. (El .env se conserva.)"
}
