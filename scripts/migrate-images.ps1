<#
  Migracion y verificacion de imagenes en Cloudinary. Ver docs/imagenes-cloudinary.md.

  La aplicacion ya no usa archivos locales: la herramienta se conserva para comprobar las URL guardadas (verify) y para
  recuperar a partir de una copia de la antigua carpeta uploads/ (-UploadDir).

  Usa la base y las variables del .env del repositorio. Nunca borra ni mueve archivos locales.

  Uso:
    .\scripts\migrate-images.ps1                          # dry-run (solo lectura, no llama a Cloudinary)
    .\scripts\migrate-images.ps1 -Mode verify             # comprueba las URL ya guardadas
    .\scripts\migrate-images.ps1 -Mode execute -Confirm MIGRAR -Limit 1   # como maximo una imagen
    .\scripts\migrate-images.ps1 -Mode execute -Confirm MIGRAR -All       # todas las pendientes

  En execute hay que indicar -Limit o -All (uno solo): olvidar el limite no migra todo.

  Requiere el jar compilado (se compila solo salvo -SkipBuild) y Java 21 o superior (JAVA_HOME).
#>
param(
    [ValidateSet('dry-run', 'execute', 'verify')]
    [string]$Mode = 'dry-run',
    [string]$Confirm = '',
    [ValidateRange(0, 10000)]
    [int]$Limit = 0,
    [switch]$All,
    [switch]$SkipBuild,
    [string]$UploadDir = 'uploads'
)

$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin\java.exe' } else { 'java' }
$jar  = Join-Path $repo 'target\vinoteca-backend-0.0.1-SNAPSHOT.jar'

if ($Mode -eq 'execute' -and $Confirm -cne 'MIGRAR') {
    throw 'La migracion real requiere -Confirm MIGRAR.'
}
if ($Mode -eq 'execute' -and ($All.IsPresent -eq ($Limit -gt 0))) {
    throw 'La migracion real requiere -Limit N (N de 1 o mas) o -All, uno solo.'
}
if ($All -and $Mode -ne 'execute') {
    throw '-All solo se usa con -Mode execute.'
}

Push-Location $repo
try {
    if (-not $SkipBuild) {
        $mvn = if ($env:MAVEN_CMD) { $env:MAVEN_CMD } else { Join-Path $repo 'mvnw.cmd' }
        & $mvn -B -ntp -q package -DskipTests
        if ($LASTEXITCODE -ne 0) { throw 'No se pudo compilar el proyecto.' }
    }

    $arguments = @(
        '-Dloader.main=com.utn.vinoteca.features.imageStorage.migration.ImageMigrationApplication',
        '-cp', $jar,
        'org.springframework.boot.loader.launch.PropertiesLauncher',
        "--app.image-migration.mode=$Mode",
        "--app.image-migration.limit=$Limit",
        "--app.image-migration.all=$($All.IsPresent.ToString().ToLower())",
        "--app.upload.dir=$UploadDir"
    )
    if ($Confirm) { $arguments += "--app.image-migration.confirm=$Confirm" }

    & $java @arguments
    exit $LASTEXITCODE
} finally {
    Pop-Location
}
