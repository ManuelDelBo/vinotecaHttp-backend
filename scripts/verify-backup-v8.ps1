<#
  Verifica el backup previo a la V8 y ensaya la migracion SOBRE UNA COPIA RESTAURADA, en una instancia descartable.

  NUNCA toca la base de desarrollo: solo lee el archivo de backup y trabaja en el esquema corralon_restore_v8_check_test
  de la instancia exclusiva de pruebas (127.0.0.1:3316).

    A. Integridad del archivo (SHA-256 guardado, cierre del volcado, tablas, INSERT de cada tabla con filas).
    B. Restauracion y comparacion: V8_00 sobre la copia = V8_00 sobre la base real (pre-1): conteos, huellas, estructura.
    C. Ensayo de la V8 sobre la copia: V8_01, V8_99, V8_00 (datos y estructura previos intactos), ddl-auto=validate con los
       datos reales, V8_90 (la copia vuelve a ser identica al backup, incluidas las dos columnas y el CHECK) y reaplicacion.

  Uso:  .\scripts\verify-backup-v8.ps1 -Backup <ruta.sql> -Pre1 <pre-1.txt de la base real>
#>
param(
    [Parameter(Mandatory = $true)][string]$Backup,
    [Parameter(Mandatory = $true)][string]$Pre1
)

$ErrorActionPreference = 'Stop'
$repo   = Resolve-Path (Join-Path $PSScriptRoot '..')
$sqlDir = Join-Path $repo 'db\manual\etapa8'
$root   = Join-Path $env:USERPROFILE 'mysql-it'
$mysql  = 'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe'
$mvn    = if ($env:MAVEN_CMD) { $env:MAVEN_CMD } else { 'mvn' }
$schema = 'corralon_restore_v8_check_test'     # esquema DESCARTABLE de la instancia de tests (3316)
if ($schema -notlike '*_test') { throw 'esquema invalido' }
$script:fails = 0
function Check([string]$name, [bool]$ok, [string]$detail = '') {
    $m = if ($ok) { 'PASS' } else { 'FAIL'; $script:fails++ }
    "{0}  {1}{2}" -f $m, $name, $(if ($detail) { "  [$detail]" } else { '' })
}

"=== A. Integridad del archivo"
$bytes = [IO.File]::ReadAllBytes($Backup)
$text  = [Text.UTF8Encoding]::new($false).GetString($bytes)
$hashNow = (Get-FileHash $Backup -Algorithm SHA256).Hash
$hashSaved = ((Get-Content "$Backup.sha256" -Raw).Trim() -split '\s+')[0]
Check 'existe y tiene contenido' ($bytes.Length -gt 0) "$($bytes.Length) bytes"
Check 'SHA-256 actual = SHA-256 guardado' ($hashNow -eq $hashSaved) $hashNow
$lastLine = ($text -split "`r?`n" | Where-Object { $_.Trim() } | Select-Object -Last 1)
Check 'termina en "-- Dump completed"' ($lastLine -like '-- Dump completed*') $lastLine
Check 'encabezado de mysqldump presente' ($text -match '-- MySQL dump')
$createTables = ([regex]::Matches($text, '(?m)^CREATE TABLE `(\w+)`') | ForEach-Object { $_.Groups[1].Value } | Sort-Object -Unique)
$insertTables = ([regex]::Matches($text, '(?m)^INSERT INTO `(\w+)`') | ForEach-Object { $_.Groups[1].Value } | Sort-Object -Unique)
Check 'CREATE TABLE = 28 tablas de corralon_db con la V7' ($createTables.Count -eq 28) "$($createTables.Count) tablas"
$pre = Get-Content $Pre1 -Raw -Encoding UTF8
$withRows = ($pre -split "`n" | Where-Object { $_ -match '^([a-z_]+)\t(\d+)\s*$' -and [int]($Matches[2]) -gt 0 } | ForEach-Object { ($_ -split "`t")[0] } | Sort-Object -Unique)
$missingInserts = $withRows | Where-Object { $_ -notin $insertTables }
Check 'toda tabla con filas tiene su INSERT' (@($missingInserts).Count -eq 0) "tablas con filas: $(@($withRows).Count); con INSERT: $(@($insertTables).Count)"
$objs = ([regex]::Matches($text, 'CREATE (?:DEFINER=[^ ]+ )?(TRIGGER|PROCEDURE|FUNCTION|EVENT|VIEW)')).Count
Check 'sin triggers/rutinas/eventos/vistas' ($objs -eq 0) "$objs encontrados"
Check 'incluye lo de la V7 (campaigns, promotions, CAMPAIGN_SEND_EMAIL)' (($text -match 'CREATE TABLE `campaigns`') -and ($text -match 'CREATE TABLE `promotions`') -and ($text -match 'CAMPAIGN_SEND_EMAIL'))
Check 'incluye el estado ANTERIOR a la V8 (last_email_sent_at, chk_campaigns_email)' (($text -match '`last_email_sent_at`') -and ($text -match 'chk_campaigns_email'))
Check 'no contiene aun send_email_on_publish' (-not ($text -match 'send_email_on_publish'))

"=== B. Restauracion obligatoria en esquema descartable (instancia de tests 3316)"
& (Join-Path $repo 'scripts\it-db.ps1') start | Out-Null
if (-not (netstat -ano -p tcp | Select-String 'LISTENING' | Select-String '127\.0\.0\.1:3316\s')) { throw 'instancia 3316 no activa' }
$rootPw = (Get-Content (Join-Path $root 'root.pw') -Raw).Trim()
$itPw   = (Get-Content (Join-Path $root 'it_db_password.pw') -Raw).Trim()
function Run([string]$db, [string]$file, [string]$fmt = '--batch') {
    $ErrorActionPreference = 'Continue'
    $env:MYSQL_PWD = $rootPw
    try {
        $d = if ($db) { "-D $db" } else { '' }
        return (cmd /c "`"$mysql`" --no-defaults --protocol=TCP --host=127.0.0.1 --port=3316 --user=root --default-character-set=utf8mb4 $fmt $d < `"$file`"" 2>&1 | Out-String)
    } finally { $env:MYSQL_PWD = $null }
}
function SqlText([string]$db, [string]$sql, [string]$fmt = '--batch') {
    $f = Join-Path $env:TEMP ([guid]::NewGuid().ToString() + '.sql')
    [IO.File]::WriteAllText($f, $sql, [Text.UTF8Encoding]::new($false))
    return Run $db $f $fmt
}
function FromSection2([string]$t) { $i = $t.IndexOf('2. conteo exacto'); if ($i -lt 0) { '' } else { ($t.Substring($i) -split "`r?`n" | Where-Object { $_.Trim() }) -join "`n" } }
function Section([string]$t, [string]$n) { $m = [regex]::Match($t, "(?ms)^$n\. .*?(?=^\d\. |\z)"); ($m.Value -split "`r?`n" | Where-Object { $_.Trim() }) -join "`n" }
$v800 = Join-Path $sqlDir 'V8_00__prevalidacion.sql'
$v801 = Join-Path $sqlDir 'V8_01__campaign_email_on_publish.sql'
$v899 = Join-Path $sqlDir 'V8_99__postvalidacion.sql'
$v890 = Join-Path $sqlDir 'V8_90__rollback.sql'
$campaignColumns = "SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, IFNULL(COLUMN_DEFAULT,'<sin default>') AS valor_por_defecto FROM information_schema.COLUMNS WHERE TABLE_SCHEMA='$schema' AND TABLE_NAME='campaigns' ORDER BY ORDINAL_POSITION;"
$campaignChecks = "SELECT CONSTRAINT_NAME, CHECK_CLAUSE FROM information_schema.CHECK_CONSTRAINTS WHERE CONSTRAINT_SCHEMA='$schema' ORDER BY CONSTRAINT_NAME;"

try {
    SqlText $null "DROP DATABASE IF EXISTS $schema; CREATE DATABASE $schema CHARACTER SET utf8mb4; GRANT ALL PRIVILEGES ON $schema.* TO 'corralon_it'@'127.0.0.1'; GRANT ALL PRIVILEGES ON $schema.* TO 'corralon_it'@'localhost';" | Out-Null
    $restoreOut = Run $schema $Backup ''
    Check 'la restauracion termina sin errores' (-not ($restoreOut -match 'ERROR')) ($restoreOut.Trim() -replace '\s+', ' ')

    $copy0 = Run $schema $v800
    Check 'V8_00 sobre la copia restaurada: sin advertencias ni errores' (-not ($copy0 -match 'Warning|ERROR'))
    Check 'V8_00 sobre la copia: ningun BLOQUEO' (-not ($copy0 -match 'BLOQUEO'))
    Check 'V8_00 sobre la copia: estado "V8 NO aplicada"' ($copy0 -match 'V8 NO aplicada')
    Check 'COPIA RESTAURADA = BASE REAL (pre-1): secciones 2 a 6 identicas' ((FromSection2 $pre) -eq (FromSection2 $copy0))
    foreach ($n in 2..6) {
        $label = @{2='conteo de las tablas';3='columnas incluidas en las huellas';4='huella global por tabla';5='estructura y objetos programables';6='coherencia de datos'}[$n]
        Check "seccion ${n}: $label" (((Section $pre $n) -eq (Section $copy0 $n)) -and (Section $pre $n).Length -gt 0)
    }
    $colsBefore   = SqlText $schema $campaignColumns
    $checksBefore = SqlText $schema $campaignChecks

    "=== C. Ensayo de la V8 sobre la copia"
    $applyOut = Run $schema $v801
    Check 'V8_01 se aplica sin errores' (-not ($applyOut -match 'ERROR')) ($applyOut.Trim() -replace '\s+', ' ')
    $post99 = Run $schema $v899
    Check 'V8_99: sin FALTANTE ni ERROR' (-not ($post99 -match 'FALTANTE|ERROR'))
    $after = Run $schema $v800
    Check 'V8_00 tras V8_01: sin advertencias ni errores' (-not ($after -match 'Warning|ERROR'))
    Check 'tras V8_01 el estado es "V8 YA aplicada"' ($after -match 'V8 YA aplicada')
    Check 'tras V8_01: datos y estructura previos IDENTICOS al backup (secciones 2 a 6)' ((FromSection2 $pre) -eq (FromSection2 $after))
    $colsAfter = SqlText $schema $campaignColumns
    Check 'campaigns: se fueron las 2 columnas del correo manual y aparecio send_email_on_publish bit(1) NOT NULL default b0' (($colsAfter -notmatch 'last_email_') -and ($colsAfter -match 'send_email_on_publish\s+bit\(1\)\s+NO\s+')) (($colsAfter -split "`r?`n" | Where-Object { $_ -match 'send_email' }) -join '')
    $campaignRow = SqlText $schema "SELECT name, active, send_email_on_publish + 0 AS flag FROM campaigns ORDER BY id;"
    "--- campanas tras V8_01:`n$($campaignRow.Trim())"
    Check 'la(s) campana(s) existente(s) quedaron con la casilla desmarcada' (-not (($campaignRow -split "`r?`n" | Select-Object -Skip 1 | Where-Object { $_.Trim() }) -match '\t1\s*$'))

    # ddl-auto=validate con los datos reales (la copia ya migrada): arranca el contexto completo, incluido el inicializador
    $env:IT_DB_URL = "jdbc:mysql://127.0.0.1:3316/$schema"; $env:IT_DB_PASSWORD = $itPw
    $log = Join-Path $env:TEMP 'verify-backup-v8-validate.log'
    $prev = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
    Push-Location $repo
    try { & $mvn -B -ntp test "-Dtest=SchemaValidationTest" "-Dsurefire.failIfNoSpecifiedTests=false" *> $log; $validateExit = $LASTEXITCODE }
    finally { Pop-Location; $ErrorActionPreference = $prev; $env:IT_DB_URL = $null; $env:IT_DB_PASSWORD = $null }
    Check 'ddl-auto=validate sobre la copia migrada con los datos reales (SchemaValidationTest)' ($validateExit -eq 0) $log

    $rb = Run $schema $v890
    Check 'V8_90 (rollback) se ejecuta sin errores' (-not ($rb -match 'ERROR')) ($rb.Trim() -replace '\s+', ' ')
    $rolled = Run $schema $v800
    Check 'tras V8_90: V8_00 sin advertencias ni errores' (-not ($rolled -match 'Warning|ERROR'))
    Check 'tras V8_90: estado "V8 NO aplicada"' ($rolled -match 'V8 NO aplicada')
    Check 'tras V8_90: LA COPIA VUELVE A SER IDENTICA AL BACKUP (secciones 2 a 6)' ((FromSection2 $pre) -eq (FromSection2 $rolled))
    Check 'tras V8_90: columnas de campaigns exactamente como en el backup (tipo, nulabilidad, default, orden)' ($colsBefore -eq (SqlText $schema $campaignColumns))
    Check 'tras V8_90: restricciones CHECK exactamente como en el backup' ($checksBefore -eq (SqlText $schema $campaignChecks))

    $again = Run $schema $v801
    Check 'reaplicacion de V8_01 tras el rollback, sin errores' (-not ($again -match 'ERROR'))
    $again99 = Run $schema $v899
    Check 'V8_99 tras la reaplicacion: sin FALTANTE ni ERROR' (-not ($again99 -match 'FALTANTE|ERROR'))
}
finally {
    SqlText $null "DROP DATABASE IF EXISTS $schema;" | Out-Null
    & (Join-Path $repo 'scripts\it-db.ps1') stop | Out-Null
    "esquema descartable eliminado; instancia de tests apagada"
}
"=== VERIFICACIONES FALLIDAS: $script:fails"
