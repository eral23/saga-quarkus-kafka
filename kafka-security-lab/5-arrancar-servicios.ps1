# =====================================================================
# Paso 5: arranca los CUATRO servicios EN MODO PRODUCCIÓN (perfil prod, sin Dev Services),
# con sus variables de entorno, igual que en un servidor de verdad. Cada uno con SU usuario de Kafka
# y SU base de datos. Los logs quedan en logs\<servicio>.log.
# Al final, "operaciones" carga el stock inicial del almacén en la base de datos de Inventario.
#
# Bloque 7e:
#   - notification-service (el cuarto): manda sus correos a Mailpit. SIN tocar el código: solo variables de
#     entorno (QUARKUS_MAILER_*). Una variable de entorno gana a application.properties.
#   - el sereno de order-service con VELAS de demo (ORDER_SAGA_TIMEOUT / ORDER_SAGA_WATCHMAN_INTERVAL):
#     en producción serían 15m / 1m; aquí 20s / 2s para ver la historia de Rosa (paso 8) en ~1,5 minutos.
# =====================================================================
param([switch]$SinCompilar)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\scripts\lab.ps1"

$null = Get-LabEnv   # crea el .env (o le añade las claves nuevas) si hace falta
$pidsFile = Get-LabPidsFile

if (Test-Path -LiteralPath $pidsFile) {
    throw "Los servicios del laboratorio ya parecen estar en marcha. Páralos primero con .\9-apagar.ps1 -SoloServicios"
}
if (Get-NetTCPConnection -LocalPort 8080 -State Listen -ErrorAction SilentlyContinue) {
    throw "El puerto 8080 está ocupado (¿tienes order-service en dev mode?). Páralo con 'q' y vuelve a intentarlo."
}

# ---------------------------------------------------------------------
# FAIL-FAST: ¿el CI (paso 4) registró los contratos? En producción los servicios NO los registran
# (auto-register=false): si falta una ficha, el servicio arranca "bien", pero el cartero del Outbox se
# atasca en la primera nota (bloqueo en cabeza de fila) y TODOS los pedidos se quedan en PENDING.
# Mejor fallar AHORA, con un mensaje claro, que descubrirlo después con un misterio.
# ---------------------------------------------------------------------
Write-Step "Comprobando que el CI ya registró los contratos (paso 4)"
$probe = & curl.exe -s -m 5 -o NUL -w "%{http_code}" "$LabRegistry/system/info"
if ($probe -ne '200') {
    throw "Apicurio no responde en $LabRegistry. ¿Ejecutaste .\2-arrancar-infraestructura.ps1?"
}
$artifacts = @(Get-LabArtifacts)
$missing = @($artifacts | Where-Object {
        (& curl.exe -s -m 5 -o NUL -w "%{http_code}" "$LabRegistry/groups/$($_.Group)/artifacts/$($_.Id)") -ne '200' })
if ($missing.Count -gt 0) {
    $missing | Select-Object -First 5 | ForEach-Object { Write-Host "   falta: $($_.Group) / $($_.Id)" -ForegroundColor Red }
    if ($missing.Count -gt 5) { Write-Host "   ... y $($missing.Count - 5) más" -ForegroundColor Red }
    throw ("Faltan $($missing.Count) de $($artifacts.Count) contratos en Apicurio. Ejecuta primero .\4-registrar-esquemas.ps1 " +
        "(en producción los servicios NO registran contratos: sin ellos, los pedidos se quedarían en PENDING).")
}
Write-Host "   Los $($artifacts.Count) contratos están registrados" -ForegroundColor Green

# Sin recepción, order-service no puede comprobar los pases: no arrancaría.
$probe = & curl.exe -s -m 5 -o NUL -w "%{http_code}" "$LabLogin/.well-known/openid-configuration"
if ($probe -ne '200') {
    throw "Keycloak no responde en $LabLogin. ¿Ejecutaste .\2-arrancar-infraestructura.ps1?"
}
Write-Host "   La recepción (Keycloak) está abierta" -ForegroundColor Green

# Los servicios (y cómo se arranca cada uno) viven en scripts\lab.ps1: Get-LabServices. El paso 8 usa la MISMA lista.
$services = @(Get-LabServices)
$serviceNames = $services | ForEach-Object { $_.Name }
if (-not $SinCompilar) {
    foreach ($svc in $serviceNames) {
        Write-Step "Compilando $svc (mvn package -DskipTests)"
        Push-Location (Join-Path $QuarkusRoot $svc)
        try {
            $previous = $ErrorActionPreference
            $ErrorActionPreference = 'Continue'
            mvn -B -q package -DskipTests 2>&1 | Where-Object { $_ -match 'ERROR' } | ForEach-Object { "   $_" }
            $exit = $LASTEXITCODE
            $ErrorActionPreference = $previous
            if ($exit -ne 0) { throw "La compilación de $svc falló" }
        } finally {
            Pop-Location
        }
    }
}

foreach ($svc in $services) {
    Write-Step "Arrancando $($svc.Name) en modo producción (usuario de Kafka: $($svc.Vars['KAFKA_USERNAME']))"
    Start-LabService $svc
}

# Cada servicio lee con un grupo que se llama como él. Si el laboratorio se reinició hace poco, Kafka puede
# tardar hasta ~45 s en olvidar a los miembros antiguos: esperamos a que cada grupo esté listo (ver lab.ps1).
Write-Step "Esperando a que Kafka tenga listos los grupos de los cuatro servicios"
Wait-LabGroupsStable $serviceNames

# ---------------------------------------------------------------------
# El stock inicial. En dev lo carga Flyway desde db/demo (%dev.quarkus.flyway.locations), pero esa propiedad
# es de BUILD: el jar de producción solo trae db/migration. En producción el stock lo carga el NEGOCIO
# (el almacén, un ERP...), no una migración. Aquí hacemos de "operaciones": copiamos el MISMO archivo
# del repo de inventory-service a su base de datos y lo ejecutamos con psql (ON CONFLICT DO NOTHING:
# ejecutarlo dos veces no "rellena" el estante).
# ---------------------------------------------------------------------
Write-Step "Operaciones carga el stock inicial en la base de datos de Inventario"
$stockSql = Join-Path $QuarkusRoot 'inventory-service\src\main\resources\db\demo\R__demo_stock.sql'
$previous = $ErrorActionPreference
$ErrorActionPreference = 'Continue'
docker cp $stockSql lab-inventory-db:/tmp/stock-inicial.sql 2>&1 | Out-Null
$out = docker exec lab-inventory-db psql -U inventory -d inventory -v ON_ERROR_STOP=1 -q -f /tmp/stock-inicial.sql 2>&1
$exit = $LASTEXITCODE
$ErrorActionPreference = $previous
if ($exit -ne 0) { $out | ForEach-Object { "   $_" }; throw "No se pudo cargar el stock inicial" }
docker exec lab-inventory-db psql -U inventory -d inventory -c "SELECT product_id, available FROM stock_items ORDER BY product_id;" |
    ForEach-Object { "   $_" }

Write-Host ""
Write-Host "Listo. Crea los pedidos con .\6-crear-pedido.ps1 y mira los logs, por ejemplo:" -ForegroundColor Green
Write-Host "   Get-Content -Wait '$LabRoot\logs\order-service.log'"
