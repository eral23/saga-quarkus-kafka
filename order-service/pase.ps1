# Pide un pase (token) en la recepcion: el Keycloak que "mvn quarkus:dev" enciende en tu maquina.
# Uso:  $ROSA = .\pase.ps1 rosa rosa        (usuario y clave)
param(
    [Parameter(Mandatory = $true)] [string] $Usuario,
    [Parameter(Mandatory = $true)] [string] $Clave
)

$recepcion = 'http://localhost:8180/realms/quarkus/protocol/openid-connect/token'
try {
    $respuesta = Invoke-RestMethod -Method Post -Uri $recepcion -Body @{
        grant_type    = 'password'
        client_id     = 'quarkus-app'
        client_secret = 'secret'
        username      = $Usuario
        password      = $Clave
    } -ErrorAction Stop
    $respuesta.access_token
} catch {
    if ($_.ErrorDetails -and $_.ErrorDetails.Message) {
        Write-Host "La recepcion NO te da el pase: $($_.ErrorDetails.Message)" -ForegroundColor Red
    } elseif ($_.Exception.Response) {
        Write-Host "La recepcion NO te da el pase: usuario o clave incorrectos ($($_.Exception.Message))" -ForegroundColor Red
    } else {
        Write-Host "La recepcion no contesta. Esta encendido 'mvn quarkus:dev'?" -ForegroundColor Red
    }
}
