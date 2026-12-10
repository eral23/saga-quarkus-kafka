# =====================================================================
# Paso 8c (bloque 7e-7, OPCIONAL): UN correo DE VERDAD, a ti mismo (o a quien pongas en LAB_REAL_EMAIL_TO).
#   .\8c-correo-real.ps1 -Ensayo   -> el ENSAYO: todo igual, pero el correo va a Mailpit (amigo@example.com). No sale nada.
#   .\8c-correo-real.ps1           -> el de verdad. Antes rellena en tu .env: LAB_REAL_EMAIL y LAB_REAL_EMAIL_APP_PASSWORD.
#
# Un correo enviado NO se deshace con un ROLLBACK. Por eso hay DOS candados independientes:
#   1) NOTIFICATION_DIRECTORY_SEND_ALL_TO  -> TODOS los correos van a UNA dirección, sea quien sea el cliente.
#   2) QUARKUS_MAILER_APPROVED_RECIPIENTS  -> la lista blanca del mailer: a cualquier OTRA dirección, no se envía.
# Y al terminar (o si algo falla) notification-service vuelve SIEMPRE a Mailpit.
# Tres papeles: $address ENTRA en el servidor y FIRMA el correo (eres tú); $to lo RECIBE (tú, o LAB_REAL_EMAIL_TO).
# Cero cambios de código: solo variables de entorno, que además desaparecen con el proceso.
# =====================================================================
param([switch]$Ensayo)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\scripts\lab.ps1"

if (-not (Get-LabPids).Contains('notification-service')) { throw "Los servicios no están en marcha. Ejecuta antes los pasos 1 a 5." }
$values = Get-LabEnv

# "pepe@correo.com" -> "pe***@correo.com": para enseñar una dirección en pantalla sin enseñarla entera.
function Hide-Address([string]$a) { return $a.Substring(0, [Math]::Min(2, $a.IndexOf('@'))) + '***' + $a.Substring($a.IndexOf('@')) }

if ($Ensayo) {
    $address = 'ensayo@example.com'   # quien firma
    $to = 'amigo@example.com'         # quien recibe (distinto a propósito: el ensayo prueba también eso)
    $masked = $to
    $smtp = @{}                       # el mismo SMTP de siempre: Mailpit
} else {
    # Sin comillas ni espacios: Gmail enseña la contraseña en grupos de 4 letras, y es fácil pegarla entre "".
    $address = "$($values['LAB_REAL_EMAIL'])" -replace '[\s"'']', ''
    $password = "$($values['LAB_REAL_EMAIL_APP_PASSWORD'])" -replace '[\s"'']', ''
    if (-not $address -or -not $password) {
        Write-Host ""
        Write-Host "   Faltan tus datos. Abre .env con el bloc de notas y rellena estas dos líneas:" -ForegroundColor Yellow
        Write-Host "      LAB_REAL_EMAIL=tu dirección de correo"
        Write-Host "      LAB_REAL_EMAIL_APP_PASSWORD=tu contraseña de APLICACIÓN (no la normal)"
        Write-Host "   Para probar sin mandar nada de verdad:  .\8c-correo-real.ps1 -Ensayo"
        return
    }
    $to = "$($values['LAB_REAL_EMAIL_TO'])" -replace '[\s"'']', ''
    if (-not $to) { $to = $address }                                           # vacía = te lo mandas a ti mismo
    foreach ($a in $address, $to) {
        if ($a -notmatch '^[^@\s]+@[^@\s]+\.[^@\s]+$') { throw "Una de las direcciones de tu .env no parece un correo. Revisa LAB_REAL_EMAIL y LAB_REAL_EMAIL_TO" }
    }
    $masked = Hide-Address $to
    Write-Host ""
    if ($to -ne $address) {
        Write-Host "   OJO: el destinatario NO eres tú. ¿Le has avisado? 'Te hemos devuelto 99.80 PEN' parece una estafa." -ForegroundColor Yellow
    }
    Write-Host "   Voy a mandar UN correo DE VERDAD:  de $(Hide-Address $address)  para $masked  (no se puede deshacer)." -ForegroundColor Yellow
    if ((Read-Host "   Escribe SI para continuar") -cne 'SI') { Write-Host "   Cancelado: no se ha mandado nada."; return }
    $smtp = @{
        QUARKUS_MAILER_HOST      = $values['LAB_REAL_SMTP_HOST']
        QUARKUS_MAILER_PORT      = $values['LAB_REAL_SMTP_PORT']
        QUARKUS_MAILER_START_TLS = 'REQUIRED'          # cifrado OBLIGATORIO: si no se puede cifrar, no se envía
        QUARKUS_MAILER_LOGIN     = 'REQUIRED'
        # Entrar con CONTRASEÑA. Sin esta línea, el cliente elige XOAUTH2 (Gmail también lo anuncia), que no usa
        # contraseñas sino tokens: Gmail responde "535 ... XOAUTH2 failed" y cuelga. (Guía del mailer de Quarkus.)
        QUARKUS_MAILER_AUTH_METHODS = 'DIGEST-MD5 CRAM-SHA256 CRAM-SHA1 CRAM-MD5 PLAIN LOGIN'
        QUARKUS_MAILER_USERNAME  = $address
        QUARKUS_MAILER_PASSWORD  = $password
        QUARKUS_MAILER_OWN_HOST_NAME = 'localhost'     # el saludo (EHLO) no revela el nombre de tu PC
    }
}

$candados = @{
    NOTIFICATION_DIRECTORY_SEND_ALL_TO     = $to                                                  # candado 1
    # Candado 2: es una expresión regular. El punto y el + se ponen entre corchetes para que signifiquen "ese carácter".
    QUARKUS_MAILER_APPROVED_RECIPIENTS     = [regex]::Replace($to, '[.+]', '[$0]')
    QUARKUS_MAILER_LOG_REJECTED_RECIPIENTS = 'true'
    QUARKUS_MAILER_FROM                    = $address                                             # firmas tú
}

function Get-NotificationService { return (Get-LabServices | Where-Object { $_.Name -eq 'notification-service' }) }

try {
    Write-Step "a) notification-service, reiniciado con los dos candados (todos los correos, solo a $masked)"
    # Antes de abrir la puerta REAL, que no quede ningún aviso viejo a medias: si no, saldría un correo de más.
    Wait-LabGroupsStable @('notification-service')
    Wait-LabGroupUpToDate 'notification-service'
    Stop-LabService 'notification-service'
    $svc = Get-NotificationService
    foreach ($extra in $smtp, $candados) { foreach ($k in $extra.Keys) { $svc.Vars[$k] = $extra[$k] } }
    Start-LabService $svc
    Wait-LabGroupsStable @('notification-service')

    Write-Step "b) La historia de Rosa (paso 8)"
    & "$PSScriptRoot\8-historia-de-rosa.ps1" -SinMailpit

    Write-Step "c) El correo"
    if ($Ensayo) {
        Write-Host "   Correos en Mailpit para ${masked}: $(@(Get-MailsTo $to).Count)   ->   http://localhost:8025" -ForegroundColor Green
    } else {
        Write-Host "   El servidor de correo ACEPTÓ el mensaje. Mira la bandeja de $masked (y la carpeta de spam)." -ForegroundColor Green
    }
} catch {
    # Lo más útil del log, con tu dirección tapada.
    $log = Join-Path $LabRoot 'logs\notification-service.log'
    Write-Host "   Algo falló: $("$_".Replace($to, $masked).Replace($address, (Hide-Address $address)))" -ForegroundColor Red
    Select-String -LiteralPath $log -Pattern 'could not be sent|did not leave|rejected|failed: 535' | Select-Object -Last 2 |
        ForEach-Object { Write-Host "      $($_.Line.Replace($to, $masked).Replace($address, (Hide-Address $address)))" }
    Write-Host "   Pistas: 535 = Gmail no acepta la contraseña de aplicación. 'did not leave within' = no hay salida al puerto 587."
} finally {
    Write-Step "d) notification-service vuelve a Mailpit (pase lo que pase)"
    Stop-LabService 'notification-service'
    Start-LabService (Get-NotificationService)
}
