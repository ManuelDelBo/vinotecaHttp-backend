<#
  PRUEBA MANUAL de correo real (Brevo): envia 3 correos de ejemplo.

  NO forma parte de ningun build. Solo envia si se indica el destinatario y se
  confirma explicitamente:

    .\scripts\mail-smoke.ps1 -To tu-correo@ejemplo.com -Confirm ENVIAR

  Carga las variables MAIL_* y APP_FRONTEND_URL del .env de la raiz, sin mostrarlas
  ni escribirlas en ningun lado, y ejecuta BrevoSmokeTest. Los correos usan datos
  de ejemplo. Consume 3 de los 300 envios diarios del plan gratuito de Brevo.
#>
param(
    [Parameter(Mandatory = $true)][string]$To,
    [Parameter(Mandatory = $true)][string]$Confirm
)

$ErrorActionPreference = 'Stop'

if ($Confirm -ne 'ENVIAR') { throw "Para enviar correos reales hay que pasar -Confirm ENVIAR." }

$repo = Resolve-Path (Join-Path $PSScriptRoot '..')
$envFile = Join-Path $repo '.env'
if (-not (Test-Path $envFile)) { throw "No existe $envFile." }

Get-Content $envFile | ForEach-Object {
    if ($_ -match '^\s*(MAIL_[A-Z_]+|APP_FRONTEND_URL)\s*=\s*(.*)\s*$') {
        [Environment]::SetEnvironmentVariable($Matches[1], $Matches[2].Trim(), 'Process')
    }
}

$env:MAIL_SMOKE_TO = $To
$env:MAIL_SMOKE_CONFIRM = 'ENVIAR'

$mvn = if ($env:MAVEN_CMD) { $env:MAVEN_CMD } else { 'mvn' }
$previous = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
try {
    Set-Location $repo
    & $mvn -B -ntp test '-Dtest=BrevoSmokeTest' '-Dsurefire.failIfNoSpecifiedTests=false'
    exit $LASTEXITCODE
} finally {
    $ErrorActionPreference = $previous
    $env:MAIL_SMOKE_TO = $null; $env:MAIL_SMOKE_CONFIRM = $null; $env:MAIL_PASSWORD = $null
}
