# Funciones comunes de los scripts del laboratorio (se cargan con: . "$PSScriptRoot\scripts\lab.ps1")

$script:LabRoot = Split-Path -Parent $PSScriptRoot
$script:QuarkusRoot = Split-Path -Parent $script:LabRoot

function Write-Step([string]$text) {
    Write-Host ""
    Write-Host "==> $text" -ForegroundColor Cyan
}

function Read-EnvFile([string]$path) {
    $values = [ordered]@{}
    foreach ($line in Get-Content -LiteralPath $path -Encoding UTF8) {
        if ($line -match '^\s*([A-Z0-9_]+)\s*=\s*(.*?)\s*$') { $values[$Matches[1]] = $Matches[2] }
    }
    return $values
}

# Lee el .env (KEY=VALUE) y devuelve un diccionario. Si no existe, lo crea copiando .env.example.
# Si el .env es de una versión anterior del laboratorio, le AÑADE las claves nuevas de .env.example
# (p. ej. las de inventory-service, bloque 6f) sin tocar las que ya tenías.
function Get-LabEnv {
    $envFile = Join-Path $script:LabRoot '.env'
    $exampleFile = Join-Path $script:LabRoot '.env.example'
    if (-not (Test-Path -LiteralPath $envFile)) {
        Copy-Item -LiteralPath $exampleFile -Destination $envFile
        Write-Host "   (creado .env a partir de .env.example)"
    }
    $values = Read-EnvFile $envFile
    $example = Read-EnvFile $exampleFile
    $missing = @($example.Keys | Where-Object { -not $values.Contains($_) })
    if ($missing.Count -gt 0) {
        $text = [IO.File]::ReadAllText($envFile)
        $add = if ($text.Length -gt 0 -and -not $text.EndsWith("`n")) { "`r`n" } else { '' }
        $add += "`r`n# Añadidas automáticamente desde .env.example`r`n"
        foreach ($key in $missing) { $add += "$key=$($example[$key])`r`n"; $values[$key] = $example[$key] }
        [IO.File]::AppendAllText($envFile, $add, (New-Object Text.UTF8Encoding($false)))
        Write-Host "   (añadidas a tu .env las claves nuevas: $($missing -join ', '))"
    }
    return $values
}

# ---------------------------------------------------------------------
# Los contratos (Avro) del laboratorio: los REGISTRA el paso 4 (el "CI") y los COMPRUEBA el paso 5.
# Una sola lista para los dos: si mañana hay un contrato nuevo, se añade AQUÍ y ninguno de los dos se queda atrás.
# ---------------------------------------------------------------------
$script:LabRegistry = 'http://localhost:8085/apis/registry/v3'

# Cada contrato, de qué repo sale (SIEMPRE el de su DUEÑO), en qué topics viaja y con qué estrategia de nombres.
# Cada DLQ lleva el MISMO contrato que su topic original (es una copia del mensaje que falló).
function Get-LabContracts {
    return @(
        @{ Source = 'order-service\src\main\avro\order-created.avsc';         Strategy = 'TopicIdStrategy'
           Topics = @('order-created') },
        @{ Source = 'payment-service\src\main\avro\payment-completed.avsc';   Strategy = 'TopicIdStrategy'
           Topics = @('payment-completed', 'payment-completed-order-dlq') },
        @{ Source = 'payment-service\src\main\avro\payment-failed.avsc';      Strategy = 'TopicIdStrategy'
           Topics = @('payment-failed', 'payment-failed-order-dlq') },
        @{ Source = 'payment-service\src\main\avro\charge-payment.avsc';      Strategy = 'TopicRecordIdStrategy'
           Topics = @('payment-commands', 'payment-commands-payment-dlq') },
        @{ Source = 'inventory-service\src\main\avro\reserve-stock.avsc';     Strategy = 'TopicRecordIdStrategy'
           Topics = @('inventory-commands', 'inventory-commands-inventory-dlq') },
        @{ Source = 'inventory-service\src\main\avro\release-stock.avsc';     Strategy = 'TopicRecordIdStrategy'
           Topics = @('inventory-commands', 'inventory-commands-inventory-dlq') },
        @{ Source = 'inventory-service\src\main\avro\stock-reserved.avsc';    Strategy = 'TopicRecordIdStrategy'
           Topics = @('inventory-events', 'inventory-events-order-dlq') },
        @{ Source = 'inventory-service\src\main\avro\stock-rejected.avsc';    Strategy = 'TopicRecordIdStrategy'
           Topics = @('inventory-events', 'inventory-events-order-dlq') },
        @{ Source = 'inventory-service\src\main\avro\stock-released.avsc';    Strategy = 'TopicRecordIdStrategy'
           Topics = @('inventory-events', 'inventory-events-order-dlq') },
        # Bloque 7e, los reembolsos (dueño: payment-service).
        # "reembolsa" viaja por payment-commands junto a ChargePayment: varios tipos en un topic -> TopicRecordIdStrategy.
        @{ Source = 'payment-service\src\main\avro\refund-payment.avsc';      Strategy = 'TopicRecordIdStrategy'
           Topics = @('payment-commands', 'payment-commands-payment-dlq') },
        # "ya devolví el dinero" tiene SU topic (un solo tipo) -> TopicIdStrategy. Lo leen DOS servicios: DOS DLQs.
        @{ Source = 'payment-service\src\main\avro\payment-refunded.avsc';    Strategy = 'TopicIdStrategy'
           Topics = @('payment-refunded', 'payment-refunded-order-dlq', 'payment-refunded-notification-dlq') }
    )
}

# ---------------------------------------------------------------------
# El LOGIN (mejora 2): Keycloak es la RECEPCIÓN. Los scripts ya no pueden comprar sin un pase (token).
# ---------------------------------------------------------------------
$script:LabKeycloak = 'http://localhost:8180'
$script:LabLogin = "$script:LabKeycloak/realms/tienda"

# Pide un pase en la recepción: usuario y clave a cambio de un token.
function Get-LabToken([string]$realm, [string]$client, [string]$user, [string]$password) {
    return (Invoke-RestMethod -Method Post -Uri "$script:LabKeycloak/realms/$realm/protocol/openid-connect/token" -Body @{
        grant_type = 'password'; client_id = $client; username = $user; password = $password }).access_token
}

# Un cliente NUEVO se da de alta en la recepción y pide su pase. Devuelve:
#   Id      -> su número (el "sub" del pase), que es su customerId en order-service
#   Headers -> la cabecera con su pase, lista para Invoke-RestMethod. El pase caduca a los 10 minutos.
function New-LabCustomer([string]$name) {
    $admin = @{ Authorization = "Bearer $(Get-LabToken 'master' 'admin-cli' 'admin' (Get-LabEnv)['LAB_KEYCLOAK_ADMIN_PASSWORD'])" }
    $user = "$name-$([guid]::NewGuid().ToString('N').Substring(0, 8))"
    $password = [guid]::NewGuid().ToString()
    $body = @{
        username = $user; enabled = $true; email = "$user@example.com"; firstName = $name; lastName = 'Cliente'
        credentials = @(@{ type = 'password'; value = $password; temporary = $false })
    } | ConvertTo-Json -Depth 5
    $created = Invoke-WebRequest -UseBasicParsing -Method Post -Uri "$script:LabKeycloak/admin/realms/tienda/users" -Headers $admin -ContentType 'application/json' -Body $body
    $token = Get-LabToken 'tienda' 'tienda-web' $user $password
    return [pscustomobject]@{
        Id      = ("$($created.Headers['Location'])" -split '/')[-1]
        User    = $user
        Token   = $token
        Headers = @{ Authorization = "Bearer $token" }
    }
}

# Las cestas (DLQ) del laboratorio: las vigila la alarma (mejora 3). Salen de la lista de contratos, sin repetir.
function Get-LabDlqs {
    return @(Get-LabContracts | ForEach-Object { $_.Topics } | Where-Object { $_ -like '*-dlq' } | Sort-Object -Unique)
}

# ReadAllText y no Get-Content: Get-Content pega propiedades ocultas al texto y ConvertTo-Json se cuelga con ellas.
function Read-Contract([string]$relativePath) {
    return [IO.File]::ReadAllText((Join-Path $script:QuarkusRoot $relativePath), [Text.Encoding]::UTF8)
}

# Calcula el nombre EXACTO que buscará el serializador, a partir del propio contrato (namespace y name):
#   TopicIdStrategy       -> grupo "default",   nombre "<topic>-value"
#   TopicRecordIdStrategy -> grupo = namespace, nombre "<topic>-<Tipo>"   ("buzón + tipo = título")
function Get-ArtifactCoordinates([string]$schemaText, [string]$topic, [string]$strategy) {
    if ($strategy -eq 'TopicRecordIdStrategy') {
        $parsed = $schemaText | ConvertFrom-Json
        return @{ Group = $parsed.namespace; Id = "$topic-$($parsed.name)" }
    }
    return @{ Group = 'default'; Id = "$topic-value" }
}

# Todas las fichas que el laboratorio necesita: una por (contrato, topic). Hoy son 22 (17 hasta el bloque 6f + 5 del 7e).
function Get-LabArtifacts {
    foreach ($contract in Get-LabContracts) {
        $schema = Read-Contract $contract.Source
        foreach ($topic in $contract.Topics) {
            $c = Get-ArtifactCoordinates $schema $topic $contract.Strategy
            [pscustomobject]@{ Group = $c.Group; Id = $c.Id; Schema = $schema; Source = (Split-Path -Leaf $contract.Source) }
        }
    }
}

# ---------------------------------------------------------------------
# Los SERVICIOS del laboratorio: CÓMO se arranca cada uno. Bloque 7e: lo usan el paso 5 (arranca los cuatro)
# y el paso 8 (apaga y vuelve a encender SOLO Pagos). Una sola lista: los dos arrancan los servicios igual.
# Cada servicio arranca en modo producción con SUS variables de entorno: su base de datos, su usuario de Kafka...
# ---------------------------------------------------------------------
function Get-LabServices {
    $labEnv = Get-LabEnv
    # Variables COMUNES (las mismas para todos los servicios)
    $common = @{
        KAFKA_BOOTSTRAP_SERVERS   = 'localhost:9093'
        KAFKA_TRUSTSTORE_PATH     = (Join-Path $script:LabRoot 'certs\truststore.p12')
        KAFKA_TRUSTSTORE_PASSWORD = $labEnv['LAB_STORE_PASSWORD']
        APICURIO_REGISTRY_URL     = 'http://localhost:8085/apis/registry/v3'
        # APICURIO_TOKEN_ENDPOINT / CLIENT_ID / CLIENT_SECRET: sin definir, porque el Apicurio del laboratorio no pide login.
    }
    $services = @(
        @{ Name = 'order-service'; Ready = 'Listening on'; Vars = @{
            DB_URL = 'jdbc:postgresql://localhost:15432/orders'; DB_USERNAME = 'orders'; DB_PASSWORD = $labEnv['ORDERS_DB_PASSWORD']
            KAFKA_USERNAME = 'order-service'; KAFKA_PASSWORD = $labEnv['ORDER_SERVICE_KAFKA_PASSWORD']
            # El login (mejora 2): qué recepción da los pases buenos. Order NO conoce ninguna clave de cliente.
            OIDC_AUTH_SERVER_URL = $script:LabLogin
            # Velas de DEMO del sereno (bloque 7e). Producción: 15m / 1m.
            ORDER_SAGA_TIMEOUT = '20s'; ORDER_SAGA_WATCHMAN_INTERVAL = '2s' } },
        @{ Name = 'payment-service'; Ready = 'started in'; Vars = @{
            DB_URL = 'jdbc:postgresql://localhost:15433/payments'; DB_USERNAME = 'payments'; DB_PASSWORD = $labEnv['PAYMENTS_DB_PASSWORD']
            KAFKA_USERNAME = 'payment-service'; KAFKA_PASSWORD = $labEnv['PAYMENT_SERVICE_KAFKA_PASSWORD'] } },
        @{ Name = 'inventory-service'; Ready = 'started in'; Vars = @{
            DB_URL = 'jdbc:postgresql://localhost:15434/inventory'; DB_USERNAME = 'inventory'; DB_PASSWORD = $labEnv['INVENTORY_DB_PASSWORD']
            KAFKA_USERNAME = 'inventory-service'; KAFKA_PASSWORD = $labEnv['INVENTORY_SERVICE_KAFKA_PASSWORD'] } },
        @{ Name = 'notification-service'; Ready = 'started in'; Vars = @{
            DB_URL = 'jdbc:postgresql://localhost:15435/notifications'; DB_USERNAME = 'notifications'; DB_PASSWORD = $labEnv['NOTIFICATIONS_DB_PASSWORD']
            KAFKA_USERNAME = 'notification-service'; KAFKA_PASSWORD = $labEnv['NOTIFICATION_SERVICE_KAFKA_PASSWORD']
            # El cartero de verdad (no el simulado), apuntando a la oficina de correos de juguete (Mailpit).
            QUARKUS_MAILER_MOCK = 'false'; QUARKUS_MAILER_HOST = 'localhost'; QUARKUS_MAILER_PORT = '1025' } }
    )
    foreach ($svc in $services) { $svc.Vars = $common + $svc.Vars }
    # El asunto del correo, si lo has puesto en tu .env (si no, vale el de application.properties).
    $subject = "$($labEnv['LAB_EMAIL_SUBJECT'])".Trim().Trim('"')
    if ($subject) { ($services | Where-Object { $_.Name -eq 'notification-service' }).Vars['NOTIFICATION_REFUND_EMAIL_SUBJECT'] = $subject }
    return $services
}

# logs\pids.txt: una línea por servicio en marcha, "<servicio> <PID>" (p. ej. "payment-service 38196").
function Get-LabPidsFile { return (Join-Path $script:LabRoot 'logs\pids.txt') }

function Get-LabPids {
    $pids = [ordered]@{}
    $file = Get-LabPidsFile
    if (Test-Path -LiteralPath $file) {
        foreach ($line in Get-Content -LiteralPath $file) {
            $parts = @("$line".Trim() -split '\s+')
            if ($parts.Count -eq 2 -and $parts[1] -match '^\d+$') { $pids[$parts[0]] = [int]$parts[1] }
        }
    }
    return $pids
}

# Arranca UN servicio (el jar ya compilado) con sus variables de entorno, apunta su PID y espera a que esté listo.
function Start-LabService($svc) {
    $logs = Join-Path $script:LabRoot 'logs'
    New-Item -ItemType Directory -Force -Path $logs | Out-Null
    $java = Join-Path (Split-Path -Parent (Get-Keytool)) 'java.exe'
    $jar = Join-Path $script:QuarkusRoot "$($svc.Name)\target\quarkus-app\quarkus-run.jar"
    if (-not (Test-Path -LiteralPath $jar)) { throw "No existe $jar. Compílalo con el paso 5 (sin -SinCompilar)." }
    $log = Join-Path $logs "$($svc.Name).log"
    # Si el servicio ya había arrancado antes (el paso 8 reinicia Pagos), su log anterior se guarda aparte.
    if (Test-Path -LiteralPath $log) { Move-Item -LiteralPath $log -Destination (Join-Path $logs "$($svc.Name).anterior.log") -Force }
    if (Test-Path -LiteralPath "$log.err") { Remove-Item -LiteralPath "$log.err" -Force }
    foreach ($k in $svc.Vars.Keys) { Set-Item -Path "env:$k" -Value $svc.Vars[$k] }
    try {
        $p = Start-Process -FilePath $java -ArgumentList "-jar `"$jar`"" -RedirectStandardOutput $log -RedirectStandardError "$log.err" -PassThru -WindowStyle Hidden
    } finally {
        foreach ($k in $svc.Vars.Keys) { Remove-Item -Path "env:$k" -ErrorAction SilentlyContinue }   # las variables no se quedan en tu terminal
    }
    Add-Content -LiteralPath (Get-LabPidsFile) -Value "$($svc.Name) $($p.Id)"
    $ready = $false
    for ($i = 0; $i -lt 60 -and -not $ready; $i++) {
        Start-Sleep -Seconds 1
        $ready = Select-String -LiteralPath $log -Pattern $svc.Ready -SimpleMatch -Quiet
        if ($p.HasExited) { Get-Content -LiteralPath $log -Tail 30; throw "$($svc.Name) se cerró al arrancar (mira $log)" }
    }
    if (-not $ready) { throw "$($svc.Name) no arrancó a tiempo (mira $log)" }
    Write-Host "   $($svc.Name) en marcha (PID $($p.Id)). Log: $log" -ForegroundColor Green
}

# Para UN servicio (por su nombre) y lo borra de logs\pids.txt.
function Stop-LabService([string]$name) {
    $pids = Get-LabPids
    if (-not $pids.Contains($name)) { Write-Host "   $name no estaba en marcha"; return }
    Stop-Process -Id $pids[$name] -Force -ErrorAction SilentlyContinue
    $file = Get-LabPidsFile
    $rest = @(Get-Content -LiteralPath $file | Where-Object { "$_".Trim() -notmatch "^$([regex]::Escape($name))\s" })
    if ($rest.Count -gt 0) { Set-Content -LiteralPath $file -Value $rest -Encoding ASCII } else { Remove-Item -LiteralPath $file -Force }
    Write-Host "   $name parado (era el PID $($pids[$name]))" -ForegroundColor Yellow
}

# Espera a que el grupo de cada servicio esté "Stable" (con al menos un miembro: order-service tiene 4, uno por
# cada canal de entrada, todos con el grupo "order-service").
# POR QUÉ (lo descubrió el propio laboratorio, bloque 7e): si un servicio se apaga DE GOLPE (Stop-Process) y se
# vuelve a encender enseguida, Kafka no sabe que el de antes murió: lo espera hasta que caduca su sesión
# (session.timeout.ms, 45 s por defecto). Mientras, el grupo se está "reorganizando" (PreparingRebalance) y los
# mensajes ESPERAN. Con las velas cortas del lab (20 s), el sereno se rendía con un pedido que solo iba LENTO:
# el sereno no distingue "lento" de "muerto". Por eso, antes de crear pedidos, esperamos a que los grupos estén listos.
# LÍMITE (honestidad): si el servicio NUEVO no consigue entrar en Kafka (p. ej. contraseña mala), los miembros muertos
# siguen figurando como "Stable" hasta que caducan, y esta función dice "listo" sin que lo esté. Mira entonces su log.
function Wait-LabGroupsStable([string[]]$groups, [int]$timeoutSeconds = 120) {
    $adminPw = (Get-LabEnv)['LAB_KAFKA_ADMIN_PASSWORD']
    $deadline = (Get-Date).AddSeconds($timeoutSeconds)
    foreach ($group in $groups) {
        $first = $true
        while ($true) {
            $out = Invoke-KafkaCli -User 'admin' -Password $adminPw -Arguments @('/opt/kafka/bin/kafka-consumer-groups.sh',
                '--bootstrap-server', 'localhost:9093', '--command-config', '/tmp/client.properties', '--describe', '--group', $group, '--state')
            # Fila: "<grupo> <coordinador> (<id>) <estrategia> <ESTADO> <#MIEMBROS>" -> las dos últimas palabras.
            $row = $out | Where-Object { $_ -match "^$([regex]::Escape($group))\s" } | Select-Object -First 1
            $cols = @("$row".Trim() -split '\s+')
            if ($row -and $cols[-2] -eq 'Stable' -and $cols[-1] -match '^\d+$' -and [int]$cols[-1] -ge 1) { break }
            if ((Get-Date) -gt $deadline) { throw "El grupo $group no se estabiliza (estado: $row)" }
            if ($first) { Write-Host "   grupo $group todavía no está listo ($($cols[-2]), $($cols[-1]) miembros): esperando..."; $first = $false }
            Start-Sleep -Seconds 3
        }
        Write-Host "   grupo $group listo: Stable, $($cols[-1]) miembro(s)" -ForegroundColor Green
    }
}

# Espera a que un grupo esté AL DÍA: todos sus mensajes leídos y su pósit GUARDADO en Kafka (LAG = 0).
# POR QUÉ: el servicio guarda su pósit cada ~5 s. Si se apaga de golpe antes, al volver RELEE los últimos mensajes.
# Los que ya mandaron correo se ignoran (bandeja de enviados), pero uno que falló y fue a la DLQ se volvería a intentar.
function Wait-LabGroupUpToDate([string]$group, [int]$timeoutSeconds = 90) {
    $adminPw = (Get-LabEnv)['LAB_KAFKA_ADMIN_PASSWORD']
    $deadline = (Get-Date).AddSeconds($timeoutSeconds)
    while ($true) {
        $out = Invoke-KafkaCli -User 'admin' -Password $adminPw -Arguments @('/opt/kafka/bin/kafka-consumer-groups.sh',
            '--bootstrap-server', 'localhost:9093', '--command-config', '/tmp/client.properties', '--describe', '--group', $group)
        # Fila: GRUPO TOPIC PARTICIÓN PÓSIT FINAL LAG ...   (en una partición vacía el FINAL es 0 y el PÓSIT es "-")
        $rows = @($out | Where-Object { $_ -match "^$([regex]::Escape($group))\s" } | ForEach-Object { ,@("$_".Trim() -split '\s+') })
        $late = @($rows | Where-Object { $_[4] -ne '0' -and $_[5] -ne '0' })
        if ($rows.Count -gt 0 -and $late.Count -eq 0) { break }
        if ((Get-Date) -gt $deadline) { throw "El grupo $group no se pone al día: $(($late | ForEach-Object { $_ -join ' ' }) -join '; ')" }
        Start-Sleep -Seconds 3
    }
    Write-Host "   grupo $group al día: nada pendiente de leer" -ForegroundColor Green
}

# ---------------------------------------------------------------------
# Mailpit (la oficina de correos de juguete) y los logs: lo usan los pasos 8 y 8b.
# ---------------------------------------------------------------------
# Mailpit responde "application/json" SIN charset, y entonces Windows PowerShell 5.1 lee el texto como ISO-8859-1
# (las tildes salen mal). Leemos los bytes tal cual y los decodificamos como UTF-8.
function Get-Mailpit([string]$path) {
    $response = Invoke-WebRequest -Uri "http://localhost:8025/api/v1$path" -UseBasicParsing
    return ([Text.Encoding]::UTF8.GetString($response.RawContentStream.ToArray()) | ConvertFrom-Json)
}

# Los correos que han llegado a Mailpit para UNA dirección.
function Get-MailsTo([string]$address) {
    return @((Get-Mailpit '/messages?limit=200').messages |
        Where-Object { @($_.To | ForEach-Object { $_.Address }) -contains $address })
}

# Espera a que aparezca un texto (expresión regular) en el log de un servicio. Si antes aparece $failPattern, no
# espera más: ya se sabe que ha ido mal.
function Wait-LabLog([string]$service, [string]$pattern, [int]$timeoutSeconds = 90, [string]$failPattern = '') {
    $log = Join-Path $script:LabRoot "logs\$service.log"
    $deadline = (Get-Date).AddSeconds($timeoutSeconds)
    while (-not (Select-String -LiteralPath $log -Pattern $pattern -Quiet)) {
        if ($failPattern -and (Select-String -LiteralPath $log -Pattern $failPattern -Quiet)) { throw "${service}: apareció '$failPattern' en su log" }
        if ((Get-Date) -gt $deadline) { throw "No apareció '$pattern' en $log tras $timeoutSeconds s" }
        Start-Sleep -Milliseconds 500
    }
}

# Busca keytool (viene con el JDK) aunque JAVA_HOME no esté definido.
function Get-Keytool {
    if ($env:JAVA_HOME -and (Test-Path -LiteralPath (Join-Path $env:JAVA_HOME 'bin\keytool.exe'))) {
        return (Join-Path $env:JAVA_HOME 'bin\keytool.exe')
    }
    $props = cmd /c "java -XshowSettings:properties -version 2>&1" | Out-String
    $m = [regex]::Match($props, 'java\.home = (.+)')
    if (-not $m.Success) { throw "No encuentro Java. ¿Está instalado el JDK 21?" }
    return (Join-Path $m.Groups[1].Value.Trim() 'bin\keytool.exe')
}

# Ejecuta una herramienta de Kafka DENTRO del contenedor, autenticada como el usuario indicado.
# Usuario y contraseña viajan como variables de entorno; kafka-client.sh crea el archivo de
# propiedades del cliente dentro del contenedor (/tmp/client.properties), nunca en tu disco.
function Invoke-KafkaCli {
    param(
        [Parameter(Mandatory)] [string]$User,
        [Parameter(Mandatory)] [string]$Password,
        [Parameter(Mandatory)] [string[]]$Arguments,
        [string]$Truststore = '',
        [string]$Stdin = ''
    )
    $dockerArgs = @('exec', '-i', '-e', "KUSER=$User", '-e', "KPASS=$Password")
    if ($Truststore) { $dockerArgs += @('-e', "KTRUST=$Truststore") }
    $dockerArgs += @('lab-kafka', 'bash', '/lab/scripts/kafka-client.sh') + $Arguments
    # Las herramientas de Kafka escriben avisos por stderr: en Windows PowerShell eso no debe parar el script.
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    if ($Stdin) { $output = $Stdin | & docker @dockerArgs 2>&1 } else { $output = & docker @dockerArgs 2>&1 }
    $ErrorActionPreference = $previous
    return ($output | ForEach-Object { "$_" })
}
