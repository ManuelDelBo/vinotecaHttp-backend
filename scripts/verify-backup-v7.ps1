<#
  Verifica el backup previo a la V7 y ensaya la migracion SOBRE UNA COPIA RESTAURADA, en una instancia descartable.

  NUNCA toca la base de desarrollo: solo lee el archivo de backup y trabaja en el esquema corralon_restore_v7_check_test
  de la instancia exclusiva de pruebas (127.0.0.1:3316).

    A. Integridad del archivo (SHA-256 guardado, cierre del volcado, tablas, INSERT de cada tabla con filas).
    B. Restauracion y comparacion: V7_00 sobre la copia = V7_00 sobre la base real (pre-1): conteos, huellas globales y por
       fila, estructura.
    C. Ensayo de la V7 sobre la copia: V7_01, V7_99, V7_00 (datos y estructura previos intactos), ddl-auto=validate con los
       datos reales, alta de los permisos como lo hace la aplicacion al arrancar, V7_90 (la copia vuelve a ser identica al
       backup) y reaplicacion.

  Uso:  .\scripts\verify-backup-v7.ps1 -Backup <ruta.sql> -Pre1 <pre-1.txt de la base real>
#>
param(
    [Parameter(Mandatory = $true)][string]$Backup,
    [Parameter(Mandatory = $true)][string]$Pre1
)

$ErrorActionPreference = 'Stop'
$repo   = Resolve-Path (Join-Path $PSScriptRoot '..')
$sqlDir = Join-Path $repo 'db\manual\etapa7'
$root   = Join-Path $env:USERPROFILE 'mysql-it'
$mysql  = 'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe'
$mvn    = if ($env:MAVEN_CMD) { $env:MAVEN_CMD } else { 'mvn' }
$schema = 'corralon_restore_v7_check_test'     # esquema DESCARTABLE de la instancia de tests (3316)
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
Check 'CREATE TABLE = 24 tablas base de corralon_db' ($createTables.Count -eq 24) "$($createTables.Count) tablas"
$pre = Get-Content $Pre1 -Raw -Encoding UTF8
$withRows = ($pre -split "`n" | Where-Object { $_ -match '^([a-z_]+)\t(\d+)\s*$' -and [int]($Matches[2]) -gt 0 } | ForEach-Object { ($_ -split "`t")[0] } | Sort-Object -Unique)
$missingInserts = $withRows | Where-Object { $_ -notin $insertTables }
Check 'toda tabla con filas tiene su INSERT' (@($missingInserts).Count -eq 0) "tablas con filas: $(@($withRows).Count); con INSERT: $(@($insertTables).Count)"
$objs = ([regex]::Matches($text, 'CREATE (?:DEFINER=[^ ]+ )?(TRIGGER|PROCEDURE|FUNCTION|EVENT|VIEW)')).Count
Check 'sin triggers/rutinas/eventos/vistas (coincide con la base: 0/0/0/0)' ($objs -eq 0) "$objs encontrados"
Check 'incluye restricciones (CHECK y claves foraneas), cart_transfers y el desglose de la V6' (($text -match 'CONSTRAINT `chk_order_items_price_breakdown` CHECK') -and ($text -match 'fk_cart_transfers_user') -and ($text -match 'original_unit_price'))
Check 'no contiene aun objetos de la V7' (-not ($text -match '`campaigns`|`promotions`|`promotion_scopes`|CAMPAIGN_CREATE'))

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
function EnumLine([string]$t) { ($t -split "`r?`n" | Where-Object { $_ -match '^permit_entity.permit sin los valores de la V7\t' }) -join '' }
function Section([string]$t, [string]$n) { $m = [regex]::Match($t, "(?ms)^$n\. .*?(?=^\d\. |\z)"); ($m.Value -split "`r?`n" | Where-Object { $_.Trim() }) -join "`n" }
$v700 = Join-Path $sqlDir 'V7_00__prevalidacion.sql'
$v701 = Join-Path $sqlDir 'V7_01__campaigns_promotions.sql'
$v799 = Join-Path $sqlDir 'V7_99__postvalidacion.sql'
$v790 = Join-Path $sqlDir 'V7_90__rollback.sql'

try {
    SqlText $null "DROP DATABASE IF EXISTS $schema; CREATE DATABASE $schema CHARACTER SET utf8mb4; GRANT ALL PRIVILEGES ON $schema.* TO 'corralon_it'@'127.0.0.1'; GRANT ALL PRIVILEGES ON $schema.* TO 'corralon_it'@'localhost';" | Out-Null
    $restoreOut = Run $schema $Backup ''
    Check 'la restauracion termina sin errores' (-not ($restoreOut -match 'ERROR')) ($restoreOut.Trim() -replace '\s+', ' ')

    $copy0 = Run $schema $v700
    Check 'V7_00 sobre la copia restaurada: sin advertencias ni errores' (-not ($copy0 -match 'Warning|ERROR'))
    Check 'V7_00 sobre la copia: ningun BLOQUEO' (-not ($copy0 -match 'BLOQUEO'))
    Check 'COPIA RESTAURADA = BASE REAL (pre-1): secciones 2 a 7 identicas' ((FromSection2 $pre) -eq (FromSection2 $copy0))
    Check 'COPIA RESTAURADA = BASE REAL (pre-1): ENUM de permisos identico' ((EnumLine $pre) -eq (EnumLine $copy0)) (EnumLine $copy0)
    foreach ($n in 2..7) {
        $label = @{2='conteo de las tablas';3='columnas incluidas en las huellas';4='huella global (9 tablas)';5='huella por fila (pedidos e items)';6='estructura y objetos programables';7='coherencia de datos'}[$n]
        Check "seccion ${n}: $label" (((Section $pre $n) -eq (Section $copy0 $n)) -and (Section $pre $n).Length -gt 0)
    }
    $enumBefore = (SqlText $schema "SELECT COLUMN_TYPE FROM information_schema.COLUMNS WHERE TABLE_SCHEMA='$schema' AND TABLE_NAME='permit_entity' AND COLUMN_NAME='permit';")

    "=== C. Ensayo de la V7 sobre la copia"
    # C0. Columna heredada de role_permits (existe en desarrollo y no en la linea base): como se comporta el alta de permisos
    $legacy = SqlText $schema "SELECT COLUMN_NAME, IS_NULLABLE, IFNULL(COLUMN_DEFAULT,'<sin default>') AS valor_por_defecto FROM information_schema.COLUMNS WHERE TABLE_SCHEMA='$schema' AND TABLE_NAME='role_permits' ORDER BY ORDINAL_POSITION;"
    "--- columnas de role_permits en la copia:`n$($legacy.Trim())"

    $applyOut = Run $schema $v701
    Check 'V7_01 se aplica sin errores' (-not ($applyOut -match 'ERROR')) ($applyOut.Trim() -replace '\s+', ' ')
    $post99 = Run $schema $v799
    Check 'V7_99: sin FALTANTE ni ERROR' (-not ($post99 -match 'FALTANTE|ERROR'))
    $after = Run $schema $v700
    Check 'V7_00 tras V7_01: sin advertencias ni errores' (-not ($after -match 'Warning|ERROR'))
    Check 'tras V7_01 el estado es "V7 YA aplicada (4 tablas nuevas presentes)"' ($after -match 'V7 YA aplicada \(4 tablas nuevas presentes\)')
    Check 'tras V7_01: datos y estructura previos IDENTICOS al backup (secciones 2 a 7)' ((FromSection2 $pre) -eq (FromSection2 $after))
    Check 'tras V7_01: el ENUM, sin los 14 valores nuevos, es identico al original' ((EnumLine $pre) -eq (EnumLine $after))
    $reapply = Run $schema $v701
    Check 'V7_01 es reejecutable en su paso del ENUM (los demas pasos fallan por existir: esperado)' ($reapply -match 'already exists')

    # Alta de permisos como la hace la aplicacion al arrancar (SecurityDataInitializer): 14 permisos y su asignacion a roles.
    $app = SqlText $schema @"
START TRANSACTION;
INSERT INTO permit_entity (permit) VALUES ('CAMPAIGN_CREATE'),('CAMPAIGN_READ'),('CAMPAIGN_LIST'),('CAMPAIGN_UPDATE'),('CAMPAIGN_ACTIVATE'),('CAMPAIGN_DEACTIVATE'),('CAMPAIGN_SEND_EMAIL'),('PROMOTION_CREATE'),('PROMOTION_READ'),('PROMOTION_LIST'),('PROMOTION_UPDATE'),('PROMOTION_ACTIVATE'),('PROMOTION_DEACTIVATE'),('PROMOTION_MANAGE_SCOPE');
INSERT INTO role_permits (role_id, permit_id) SELECT r.id, p.id FROM role_entity r, permit_entity p WHERE r.role = 'ROLE_ADMIN' AND p.permit LIKE 'CAMPAIGN\\_%';
SELECT 'permisos nuevos' AS control, COUNT(*) AS cantidad FROM permit_entity WHERE permit LIKE 'CAMPAIGN\\_%' OR permit LIKE 'PROMOTION\\_%';
ROLLBACK;
"@
    Check 'alta de los 14 permisos y su asignacion a ADMIN (como hace la aplicacion al arrancar)' (($app -notmatch 'ERROR') -and ($app -match 'permisos nuevos\s+14')) ($app.Trim() -replace '\s+', ' ')

    # ddl-auto=validate con los datos reales (la copia ya migrada): arranca el contexto completo, incluido el inicializador
    $env:IT_DB_URL = "jdbc:mysql://127.0.0.1:3316/$schema"; $env:IT_DB_PASSWORD = $itPw
    $log = Join-Path $env:TEMP 'verify-backup-v7-validate.log'
    $prev = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
    Push-Location $repo
    try { & $mvn -B -ntp test "-Dtest=SchemaValidationTest" "-Dsurefire.failIfNoSpecifiedTests=false" *> $log; $validateExit = $LASTEXITCODE }
    finally { Pop-Location; $ErrorActionPreference = $prev; $env:IT_DB_URL = $null; $env:IT_DB_PASSWORD = $null }
    Check 'ddl-auto=validate sobre la copia migrada con los datos reales (SchemaValidationTest)' ($validateExit -eq 0) $log

    $rb = Run $schema $v790
    Check 'V7_90 (rollback) se ejecuta sin errores' (-not ($rb -match 'ERROR')) ($rb.Trim() -replace '\s+', ' ')
    $rolled = Run $schema $v700
    Check 'tras V7_90: V7_00 sin advertencias ni errores' (-not ($rolled -match 'Warning|ERROR'))
    Check 'tras V7_90: estado "V7 NO aplicada"' ($rolled -match 'V7 NO aplicada')
    Check 'tras V7_90: LA COPIA VUELVE A SER IDENTICA AL BACKUP (secciones 2 a 7)' ((FromSection2 $pre) -eq (FromSection2 $rolled))
    $enumAfter = (SqlText $schema "SELECT COLUMN_TYPE FROM information_schema.COLUMNS WHERE TABLE_SCHEMA='$schema' AND TABLE_NAME='permit_entity' AND COLUMN_NAME='permit';")
    Check 'tras V7_90: el ENUM de permisos es exactamente el original' ($enumBefore -eq $enumAfter)
    $legacyAfter = SqlText $schema "SELECT COLUMN_NAME, IS_NULLABLE, IFNULL(COLUMN_DEFAULT,'<sin default>') AS valor_por_defecto FROM information_schema.COLUMNS WHERE TABLE_SCHEMA='$schema' AND TABLE_NAME='role_permits' ORDER BY ORDINAL_POSITION;"
    Check 'tras V7_90: role_permits como en el backup' ($legacy -eq $legacyAfter)

    $again = Run $schema $v701
    Check 'reaplicacion de V7_01 tras el rollback, sin errores' (-not ($again -match 'ERROR'))
    $again99 = Run $schema $v799
    Check 'V7_99 tras la reaplicacion: sin FALTANTE ni ERROR' (-not ($again99 -match 'FALTANTE|ERROR'))
}
finally {
    SqlText $null "DROP DATABASE IF EXISTS $schema;" | Out-Null
    & (Join-Path $repo 'scripts\it-db.ps1') stop | Out-Null
    "esquema descartable eliminado; instancia de tests apagada"
}
"=== VERIFICACIONES FALLIDAS: $script:fails"
