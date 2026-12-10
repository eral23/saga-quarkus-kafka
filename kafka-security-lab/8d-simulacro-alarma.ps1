# =====================================================================
# Paso 8d (mejora 3): SIMULACRO de la alarma de las cestas (DLQ). Como un simulacro de incendio: no hay fuego de verdad.
#   1) El administrador de Kafka deja un mensaje de prueba en CADA cesta, con su etiqueta (dead-letter-reason),
#      igual que hace un servicio cuando aparta un mensaje que no puede procesar.
#   2) La alarma (notification-service) los ve, y manda un correo al equipo por cada uno.
#   3) Miramos en Mailpit si llegó el correo de cada cesta. Si falta alguno, la alarma está CIEGA en esa cesta
#      (seguramente le falta un permiso: paso 3).
# =====================================================================
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\scripts\lab.ps1"

if (-not (Get-LabPids).Contains('notification-service')) { throw "notification-service no está en marcha. Ejecuta antes los pasos 1 a 5." }
$adminPw = (Get-LabEnv)['LAB_KAFKA_ADMIN_PASSWORD']
$team = 'equipo@example.com'
$marca = "SIMULACRO-$([guid]::NewGuid().ToString('N').Substring(0, 6))"   # para reconocer los correos de ESTE simulacro
$dlqs = @(Get-LabDlqs)

Write-Step "1) Dejamos un mensaje de prueba en cada una de las $($dlqs.Count) cestas"
foreach ($dlq in $dlqs) {
    # Formato de la herramienta: cabeceras <TAB> clave <TAB> mensaje. La primera cabecera ("origen") no se usa: PowerShell
    # puede poner una marca invisible (BOM) al principio del texto, y estropearía el nombre de la cabecera que importa.
    $out = Invoke-KafkaCli -User 'admin' -Password $adminPw -Stdin "origen:simulacro,dead-letter-reason:$marca`tpedido-de-prueba`tmensaje roto de mentira" -Arguments @(
        '/opt/kafka/bin/kafka-console-producer.sh', '--bootstrap-server', 'localhost:9093', '--producer.config', '/tmp/client.properties',
        '--topic', $dlq, '--property', 'parse.headers=true', '--property', 'parse.key=true')
    if ($out -match 'Exception|ERROR') { $out | Select-Object -Last 5 | ForEach-Object { "      $_" }; throw "No se pudo dejar el mensaje en $dlq" }
    Write-Host "   $dlq"
}

Write-Step "2) ¿Suena la alarma? Esperando los correos (hasta 60 s)"
$deadline = (Get-Date).AddSeconds(60)
do {
    Start-Sleep -Seconds 2
    $mails = @(Get-MailsTo $team | Where-Object { $_.Snippet -match $marca })
} while ($mails.Count -lt $dlqs.Count -and (Get-Date) -lt $deadline)

Write-Step "3) Resultado"
$ciegas = 0
foreach ($dlq in $dlqs) {
    if ($mails | Where-Object { $_.Subject -like "*$dlq*" }) {
        Write-Host "   ✅ $dlq -> el equipo recibió el correo" -ForegroundColor Green
    } else {
        Write-Host "   ❌ $dlq -> NADIE avisó" -ForegroundColor Red; $ciegas++
    }
}
if ($ciegas -eq 0) {
    Write-Host "   La alarma vigila las $($dlqs.Count) cestas. Míralo en http://localhost:8025" -ForegroundColor Green
} else {
    Write-Host "   La alarma está CIEGA en $ciegas de $($dlqs.Count) cestas. ¿Tiene permiso para leerlas? (paso 3)" -ForegroundColor Yellow
}
