<#
  Instancia MySQL EXCLUSIVA para las pruebas de integracion.

  Usa los binarios de MySQL 8.0 ya instalados, pero NO es el servicio MySQL80
  ni la base de desarrollo: tiene su propia carpeta (%USERPROFILE%\mysql-it),
  su propio my.ini y escucha solo en 127.0.0.1:3316. Las contrasenas viven en
  esa carpeta, fuera de los repositorios.

  Uso:
    .\scripts\it-db.ps1 status
    .\scripts\it-db.ps1 start
    .\scripts\it-db.ps1 maven -B -ntp verify -Pintegration      # pasa IT_DB_PASSWORD a Maven
    .\scripts\it-db.ps1 stop
#>
param(
    [Parameter(Mandatory = $true, Position = 0)]
    [ValidateSet('status', 'start', 'stop', 'maven')]
    [string]$Action,

    [Parameter(ValueFromRemainingArguments = $true)]
    [string[]]$MavenArgs
)

$ErrorActionPreference = 'Stop'

$root   = Join-Path $env:USERPROFILE 'mysql-it'
$ini    = Join-Path $root 'my.ini'
$bin    = 'C:\Program Files\MySQL\MySQL Server 8.0\bin'
$port   = 3316
$listen = { [bool](netstat -ano -p tcp | Select-String 'LISTENING' | Select-String "127\.0\.0\.1:$port\s") }

if (-not (Test-Path $ini)) {
    throw "No existe $ini. Falta crear la instancia (ver docs/pruebas-integracion.md)."
}

switch ($Action) {
    'status' {
        if (& $listen) { "Instancia de tests ACTIVA en 127.0.0.1:$port" } else { "Instancia de tests APAGADA" }
    }
    'start' {
        if (& $listen) { "Ya estaba activa en 127.0.0.1:$port"; break }
        Start-Process -FilePath (Join-Path $bin 'mysqld.exe') `
            -ArgumentList "`"--defaults-file=$ini`"", '--console' -WindowStyle Hidden `
            -RedirectStandardOutput (Join-Path $root 'mysqld-stdout.log') `
            -RedirectStandardError (Join-Path $root 'mysqld-stderr.log')
        for ($i = 0; $i -lt 60 -and -not (& $listen); $i++) { Start-Sleep -Seconds 1 }
        if (& $listen) { "Instancia de tests activa en 127.0.0.1:$port" } else { throw "No arranco; revisa $root\mysqld-error.log" }
    }
    'stop' {
        $env:MYSQL_PWD = (Get-Content (Join-Path $root 'root.pw') -Raw)
        try {
            & (Join-Path $bin 'mysqladmin.exe') --no-defaults --protocol=TCP --host=127.0.0.1 --port=$port --user=root shutdown
        } finally { Remove-Item Env:MYSQL_PWD -ErrorAction SilentlyContinue }
        'Instancia de tests apagada'
    }
    'maven' {
        $env:IT_DB_PASSWORD = (Get-Content (Join-Path $root 'it_db_password.pw') -Raw)
        $mvn = if ($env:MAVEN_CMD) { $env:MAVEN_CMD } else { 'mvn' }
        # Maven escribe avisos por stderr: no deben cortar la ejecucion.
        $ErrorActionPreference = 'Continue'
        & $mvn @MavenArgs
        exit $LASTEXITCODE
    }
}
