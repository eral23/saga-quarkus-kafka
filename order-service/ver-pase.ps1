# Muestra el contenido de un token JWT.
# Uso:  .\ver-pase.ps1 $ROSA
param([Parameter(Mandatory = $true)] [string] $Pase)

# Un JWT tiene tres partes: cabecera.datos.firma
$datos = $Pase.Split('.')[1].Replace('-', '+').Replace('_', '/')
$datos = $datos.PadRight($datos.Length + (4 - $datos.Length % 4) % 4, '=')
$json = [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($datos)) | ConvertFrom-Json

[PSCustomObject]@{
    'sub  (numero de cliente)' = $json.sub
    'upn  (usuario)'           = $json.upn
    'iss  (quien dio el pase)' = $json.iss
    'exp  (caduca a las)'      = [DateTimeOffset]::FromUnixTimeSeconds($json.exp).LocalDateTime.ToString('HH:mm:ss')
} | Format-List
