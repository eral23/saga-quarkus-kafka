# =====================================================================
# Paso 1: los certificados (el "DNI" de Kafka y en quién confiamos).
#   ca.p12                    -> la AUTORIDAD CERTIFICADORA del laboratorio (quien firma los DNI)
#   kafka.keystore.p12        -> el DNI de Kafka (certificado + clave privada), FIRMADO por la CA
#   truststore.p12            -> "confío en lo que firme esta CA" (lo usan los servicios)
#   impostor-truststore.p12   -> confía en OTRA CA (para el ataque del impostor, paso 7)
# =====================================================================
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\scripts\lab.ps1"

$labEnv = Get-LabEnv
$pw = $labEnv['LAB_STORE_PASSWORD']
$keytool = Get-Keytool
$certs = Join-Path $LabRoot 'certs'

if (Test-Path -LiteralPath (Join-Path $certs 'truststore.p12')) {
    Write-Host "Los certificados ya existen en $certs (bórralos con 9-apagar.ps1 -BorrarTodo si quieres regenerarlos)."
    return
}
New-Item -ItemType Directory -Force -Path $certs | Out-Null
# Si quedó una generación a medias (por un error anterior), se empieza de cero.
Get-ChildItem -LiteralPath $certs -File | ForEach-Object { Remove-Item -LiteralPath $_.FullName -Force }

function Invoke-Keytool([string[]]$keytoolArgs) {
    # keytool escribe sus mensajes normales por stderr: en Windows PowerShell eso no debe contar como error.
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    & $keytool @keytoolArgs 2>&1 | Out-Null
    $exit = $LASTEXITCODE
    $ErrorActionPreference = $previous
    if ($exit -ne 0) { throw "keytool falló: $($keytoolArgs -join ' ')" }
}

Write-Step "1/5 Creando la autoridad certificadora (CA) del laboratorio"
Invoke-Keytool @('-genkeypair', '-alias', 'lab-ca', '-keyalg', 'RSA', '-keysize', '2048', '-validity', '365',
    '-dname', 'CN=Lab CA', '-ext', 'bc:c', '-keystore', "$certs\ca.p12", '-storetype', 'PKCS12', '-storepass', $pw)
Invoke-Keytool @('-exportcert', '-rfc', '-alias', 'lab-ca', '-keystore', "$certs\ca.p12", '-storepass', $pw, '-file', "$certs\ca.crt")

Write-Step "2/5 Creando la clave de Kafka y su solicitud de firma (CSR)"
Invoke-Keytool @('-genkeypair', '-alias', 'kafka', '-keyalg', 'RSA', '-keysize', '2048', '-validity', '365',
    '-dname', 'CN=localhost', '-keystore', "$certs\kafka.keystore.p12", '-storetype', 'PKCS12', '-storepass', $pw)
Invoke-Keytool @('-certreq', '-alias', 'kafka', '-keystore', "$certs\kafka.keystore.p12", '-storepass', $pw, '-file', "$certs\kafka.csr")

Write-Step "3/5 La CA firma el certificado de Kafka (válido para 'localhost')"
Invoke-Keytool @('-gencert', '-rfc', '-alias', 'lab-ca', '-keystore', "$certs\ca.p12", '-storepass', $pw,
    '-infile', "$certs\kafka.csr", '-outfile', "$certs\kafka.crt", '-validity', '365',
    '-ext', 'SAN=dns:localhost,dns:kafka,ip:127.0.0.1')
Invoke-Keytool @('-importcert', '-noprompt', '-alias', 'lab-ca', '-file', "$certs\ca.crt", '-keystore', "$certs\kafka.keystore.p12", '-storepass', $pw)
Invoke-Keytool @('-importcert', '-noprompt', '-alias', 'kafka', '-file', "$certs\kafka.crt", '-keystore', "$certs\kafka.keystore.p12", '-storepass', $pw)

Write-Step "4/5 Creando el truststore de los servicios (confían en la CA del laboratorio)"
Invoke-Keytool @('-importcert', '-noprompt', '-alias', 'lab-ca', '-file', "$certs\ca.crt", '-keystore', "$certs\truststore.p12", '-storetype', 'PKCS12', '-storepass', $pw)

Write-Step "5/5 Creando un truststore 'impostor' (confía en OTRA CA) para el ataque del paso 7"
Invoke-Keytool @('-genkeypair', '-alias', 'otra-ca', '-keyalg', 'RSA', '-keysize', '2048', '-validity', '365',
    '-dname', 'CN=Otra CA', '-ext', 'bc:c', '-keystore', "$certs\otra-ca.p12", '-storetype', 'PKCS12', '-storepass', $pw)
Invoke-Keytool @('-exportcert', '-rfc', '-alias', 'otra-ca', '-keystore', "$certs\otra-ca.p12", '-storepass', $pw, '-file', "$certs\otra-ca.crt")
Invoke-Keytool @('-importcert', '-noprompt', '-alias', 'otra-ca', '-file', "$certs\otra-ca.crt", '-keystore', "$certs\impostor-truststore.p12", '-storetype', 'PKCS12', '-storepass', $pw)

Write-Host ""
Write-Host "Listo. Certificados en: $certs" -ForegroundColor Green
Get-ChildItem -LiteralPath $certs | ForEach-Object { "   " + $_.Name }
