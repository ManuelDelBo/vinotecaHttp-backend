<#
  Verifica los scripts SQL de db/manual/etapa2 en una base DESCARTABLE.

  Que hace, siempre en la instancia exclusiva de pruebas (127.0.0.1:3316) y en el
  esquema corralon_it_schema_test (nunca en la base de desarrollo):

    1. Recrea el esquema vacio (DROP/CREATE solo de ese nombre).
    2. Carga la linea base reconstruida (db/manual/etapa2/baseline) y datos legados.
    3. Comprueba que, SIN los scripts V2, ddl-auto=validate FALLA (control negativo).
    4. Aplica V2_00, V2_01..V2_05, V2_06A..D y V2_99. Con SOLO etapa2, validate debe
       seguir FALLANDO (las entidades ya requieren etapa3).
    4b. Aplica etapa3 (V3_01 y V3_99: verificacion de correo, con backfill).
    5. Comprueba que, CON los scripts, ddl-auto=validate PASA con las entidades actuales.
    6. Prueba V3_90 y V2_90 (rollbacks) en el mismo esquema y vuelve a aplicar todo.

  Requisitos: instancia activa (scripts\it-db.ps1 start) y Maven (MAVEN_CMD).
  Uso:  .\scripts\verify-schema.ps1
#>
param([switch]$SkipRollback)

$ErrorActionPreference = 'Stop'

$schema = 'corralon_it_schema_test'
$root   = Join-Path $env:USERPROFILE 'mysql-it'
$bin    = 'C:\Program Files\MySQL\MySQL Server 8.0\bin'
$mysql  = Join-Path $bin 'mysql.exe'
$sqlDir = Join-Path $PSScriptRoot '..\db\manual\etapa2' | Resolve-Path
$sql3Dir = Join-Path $PSScriptRoot '..\db\manual\etapa3' | Resolve-Path
$mvn    = if ($env:MAVEN_CMD) { $env:MAVEN_CMD } else { 'mvn' }

if ($schema -notlike '*_test') { throw "El esquema '$schema' no termina en _test." }
if (-not (netstat -ano -p tcp | Select-String 'LISTENING' | Select-String '127\.0\.0\.1:3316\s')) {
    throw 'La instancia de tests no esta activa. Ejecuta: scripts\it-db.ps1 start'
}

$rootPw = (Get-Content (Join-Path $root 'root.pw') -Raw)
$itPw   = (Get-Content (Join-Path $root 'it_db_password.pw') -Raw)

function Invoke-Mysql([string]$password, [string]$user, [string]$database, [string]$file, [string]$query) {
    $common = "--no-defaults --protocol=TCP --host=127.0.0.1 --port=3316 --user=$user --default-character-set=utf8mb4 --batch --table"
    $env:MYSQL_PWD = $password
    try {
        if ($file) {
            $cmd = "`"$mysql`" $common -D $database < `"$file`""
            $out = cmd /c $cmd 2>&1
        } else {
            $out = & $mysql ($common -split ' ') -e $query 2>&1
        }
        if ($LASTEXITCODE -ne 0) { throw "mysql fallo ($file$query): $out" }
        return $out
    } finally { $env:MYSQL_PWD = $null }
}

function Invoke-SchemaTest {
    $env:IT_DB_URL = "jdbc:mysql://127.0.0.1:3316/$schema"
    $env:IT_DB_PASSWORD = $itPw
    $previous = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
    try {
        & $mvn -B -ntp test "-Dtest=SchemaValidationTest" "-Dsurefire.failIfNoSpecifiedTests=false" *> $script:lastLog
        return $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $previous
        $env:IT_DB_URL = $null; $env:IT_DB_PASSWORD = $null
    }
}

function Apply([string[]]$files) {
    foreach ($f in $files) {
        Write-Host "  aplicando $f"
        Invoke-Mysql $itPw 'corralon_it' $schema (Join-Path $sqlDir $f) $null | Out-Null
    }
}

$core = 'V2_01__orders_checkout.sql', 'V2_02__orders_delivery_snapshot.sql', 'V2_03__order_items_snapshot.sql',
        'V2_04__stock_movements_traceability.sql', 'V2_05__integrity_constraints.sql'
$stage3 = 'V3_01__email_verification.sql'
$optional = 'V2_06A__opt_orders_idempotency_pair.sql', 'V2_06B__opt_orders_cancelled_coherence.sql',
            'V2_06C__opt_orders_cancellation_reason.sql', 'V2_06D__opt_stock_movements_resulting_stock.sql'

Write-Host "1) Recreando $schema (instancia exclusiva 127.0.0.1:3316)"
Invoke-Mysql $rootPw 'root' $null $null "DROP DATABASE IF EXISTS $schema; CREATE DATABASE $schema CHARACTER SET utf8mb4; GRANT ALL PRIVILEGES ON $schema.* TO 'corralon_it'@'127.0.0.1'; GRANT ALL PRIVILEGES ON $schema.* TO 'corralon_it'@'localhost';" | Out-Null

Write-Host '2) Linea base reconstruida + datos legados'
Invoke-Mysql $itPw 'corralon_it' $schema (Join-Path $sqlDir 'baseline\V1__baseline_reconstruida.sql') $null | Out-Null
Invoke-Mysql $itPw 'corralon_it' $schema (Join-Path $sqlDir 'baseline\V1_seed_datos_legacy.sql') $null | Out-Null

Write-Host '3) Control negativo: validate debe FALLAR sobre la linea base'
$script:lastLog = Join-Path $env:TEMP 'verify-schema-baseline.log'
$negative = Invoke-SchemaTest
if ($negative -eq 0) { throw 'El control negativo paso: validate NO detecta la diferencia, la verificacion no sirve.' }
Write-Host '   OK: validate falla sobre la linea base (como se esperaba)'

Write-Host '4) Scripts V2'
Write-Host '  V2_00 (prevalidacion, solo lectura)'
Invoke-Mysql $itPw 'corralon_it' $schema (Join-Path $sqlDir 'V2_00__prevalidacion.sql') $null | Out-Null
Apply $core
Apply $optional
Write-Host '  V2_99 (postvalidacion)'
$post = Invoke-Mysql $itPw 'corralon_it' $schema (Join-Path $sqlDir 'V2_99__postvalidacion.sql') $null | Out-String
if ($post -match 'FALTANTE') { Write-Host $post; throw 'V2_99 informa objetos FALTANTES.' }
Write-Host '   OK: V2_99 sin objetos faltantes'

Write-Host '   Control negativo: con SOLO etapa2, validate debe seguir fallando (falta etapa3)'
$script:lastLog = Join-Path $env:TEMP 'verify-schema-sin-etapa3.log'
if ((Invoke-SchemaTest) -eq 0) { throw 'Con solo etapa2 validate paso: las entidades no estan exigiendo etapa3.' }
Write-Host '   OK: validate falla sin etapa3'

Write-Host '4b) Scripts V3 (verificacion de correo)'
Invoke-Mysql $itPw 'corralon_it' $schema (Join-Path $sql3Dir $stage3) $null | Out-Null
$post3 = Invoke-Mysql $itPw 'corralon_it' $schema (Join-Path $sql3Dir 'V3_99__postvalidacion.sql') $null | Out-String
if ($post3 -match 'FALTANTE|ERROR') { Write-Host $post3; throw 'V3_99 informa objetos FALTANTES o usuarios sin verificar.' }
Write-Host '   OK: V3_99 sin faltantes; los usuarios existentes quedaron verificados'

Write-Host '5) ddl-auto=validate con las entidades actuales'
$script:lastLog = Join-Path $env:TEMP 'verify-schema-migrated.log'
if ((Invoke-SchemaTest) -ne 0) { throw "validate FALLA con el esquema migrado. Ver $script:lastLog" }
Write-Host '   OK: las entidades actuales son compatibles con el esquema migrado'

if (-not $SkipRollback) {
    Write-Host '6) Rollback V3_90 y V2_90, y reaplicacion'
    Invoke-Mysql $itPw 'corralon_it' $schema (Join-Path $sql3Dir 'V3_90__rollback.sql') $null | Out-Null
    # V2_90 trae comentados los bloques de los CHECK opcionales (06A..06D), que solo
    # hay que descomentar si se aplicaron. Aca se aplicaron todos: se descomentan en
    # una copia temporal, sin tocar el archivo original.
    $rollback = Join-Path $env:TEMP 'V2_90__rollback_con_opcionales.sql'
    (Get-Content (Join-Path $sqlDir 'V2_90__rollback.sql')) -replace '^-- (ALTER TABLE \w+ DROP CHECK chk_(orders|stock_movements)_\w+;)$', '$1' |
        Set-Content -Path $rollback -Encoding utf8
    Invoke-Mysql $itPw 'corralon_it' $schema $rollback $null | Out-Null
    $script:lastLog = Join-Path $env:TEMP 'verify-schema-rolledback.log'
    if ((Invoke-SchemaTest) -eq 0) { throw 'Tras el rollback validate sigue pasando: el rollback no revirtio el esquema.' }
    Write-Host '   OK: tras el rollback validate vuelve a fallar'
    Apply $core
    Apply $optional
    Invoke-Mysql $itPw 'corralon_it' $schema (Join-Path $sql3Dir $stage3) $null | Out-Null
    $script:lastLog = Join-Path $env:TEMP 'verify-schema-reapplied.log'
    if ((Invoke-SchemaTest) -ne 0) { throw "validate falla tras reaplicar. Ver $script:lastLog" }
    Write-Host '   OK: reaplicados, validate pasa'
}

Write-Host "`nVERIFICACION COMPLETA. Base de desarrollo: no utilizada."
