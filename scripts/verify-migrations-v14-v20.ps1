<#
  Verifica las migraciones V14 a V20 en una base DESCARTABLE. Corre en Windows (PowerShell 5.1) y en Linux (pwsh).

  Solo usa un servidor de pruebas en 127.0.0.1:3316 y el esquema corralon_it_migrations_test, que BORRA y recrea.
  No modifica los scripts SQL. V13 queda fuera: es una regularizacion de datos de desarrollo.

  Por defecto NO ejecuta ninguna reversa. Con -IncludeRollbacks ademas revierte de V20 a V14 (con datos ficticios),
  compara la estructura y reaplica.

  Servidor de pruebas:
    local : scripts\it-db.ps1 start
    CI    : contenedor MySQL descartable (ver .github/workflows/ci.yml)
  Contrasenas: IT_DB_ROOT_PASSWORD e IT_DB_PASSWORD; sin ellas, los archivos de %USERPROFILE%\mysql-it.
  Cliente mysql: MYSQL_BIN (carpeta), el de MySQL 8.0 en Windows o el que este en el PATH.
  Maven: el wrapper del proyecto (o MAVEN_CMD).
#>
param(
    [switch]$IncludeRollbacks,
    [string]$StructureDump
)

$ErrorActionPreference = 'Stop'

$port   = 3316
$schema = 'corralon_it_migrations_test'
$onWindows = $env:OS -eq 'Windows_NT'
$root   = Join-Path $HOME 'mysql-it'
$repo   = Split-Path $PSScriptRoot -Parent
$db     = Join-Path $repo 'db/manual'
$tmpDir = [IO.Path]::GetTempPath()
$mvn    = if ($env:MAVEN_CMD) { $env:MAVEN_CMD } elseif ($onWindows) { Join-Path $repo 'mvnw.cmd' } else { Join-Path $repo 'mvnw' }

function Find-Client([string]$name) {
    $file = if ($onWindows) { "$name.exe" } else { $name }
    if ($env:MYSQL_BIN) { return Join-Path $env:MYSQL_BIN $file }
    if ($onWindows) {
        $installed = Join-Path 'C:\Program Files\MySQL\MySQL Server 8.0\bin' $file
        if (Test-Path $installed) { return $installed }
    }
    $found = Get-Command $file -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
    if (-not $found) { throw "No se encontro el cliente '$file'. Definir MYSQL_BIN." }
    return $found.Source
}
$mysql = Find-Client 'mysql'

function Get-Password([string]$variable, [string]$file) {
    $value = [Environment]::GetEnvironmentVariable($variable)
    if ($value) { return $value.Trim() }
    $path = Join-Path $root $file
    if (-not (Test-Path $path)) { throw "Falta la variable $variable (o el archivo $path)." }
    return (Get-Content $path -Raw).Trim()
}

# Conexion fija: ningun parametro ni variable puede cambiar el destino.
$connection = "--no-defaults --protocol=TCP --host=127.0.0.1 --port=$port --default-character-set=utf8mb4 --binary-as-hex"

if ($schema -notmatch '_test$') { throw "El esquema '$schema' no termina en _test." }
$probe = New-Object Net.Sockets.TcpClient
try { $probe.Connect('127.0.0.1', $port) }
catch { throw "No hay un servidor de pruebas en 127.0.0.1:$port (local: scripts\it-db.ps1 start)." }
finally { $probe.Close() }

$rootPw = Get-Password 'IT_DB_ROOT_PASSWORD' 'root.pw'
$itPw   = Get-Password 'IT_DB_PASSWORD' 'it_db_password.pw'

# Ejecuta el cliente mysql enviando los bytes por la entrada estandar (igual en Windows y Linux).
function Invoke-Client([string]$user, [string]$password, [string]$arguments, [byte[]]$inputBytes) {
    $info = New-Object Diagnostics.ProcessStartInfo
    $info.FileName = $mysql
    $info.Arguments = "$connection --user=$user $arguments"
    $info.UseShellExecute = $false
    $info.RedirectStandardInput = $true
    $info.RedirectStandardOutput = $true
    $info.RedirectStandardError = $true
    $info.StandardOutputEncoding = New-Object Text.UTF8Encoding($false)
    $env:MYSQL_PWD = $password
    try { $process = [Diagnostics.Process]::Start($info) } finally { $env:MYSQL_PWD = $null }
    $stdout = $process.StandardOutput.ReadToEndAsync()
    $stderr = $process.StandardError.ReadToEndAsync()
    if ($inputBytes) {
        # Si el cliente corta en un error, la escritura puede fallar: el motivo sale por stderr y el codigo de salida.
        try { $process.StandardInput.BaseStream.Write($inputBytes, 0, $inputBytes.Length) } catch [IO.IOException] { }
    }
    try { $process.StandardInput.Close() } catch [IO.IOException] { }
    $process.WaitForExit()
    $out = ($stdout.Result -replace "`r", '').TrimEnd("`n")
    if ($process.ExitCode -ne 0) { throw "mysql: $($stderr.Result.Trim())`n$out" }
    return $out
}

# V19_90 borra avisos ANTES de fallar si V20 sigue aplicada (el ENUM todavia tiene PAYMENT_ALERT). El script original
# no se modifica: se impide ejecutarlo desde aca mientras quede cualquier parte de V20.
function Assert-RollbackAllowed([string]$relative) {
    if ($relative -notmatch 'V19_90') { return }
    $remains = [int](Invoke-Sql @"
SELECT (SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE()
          AND TABLE_NAME IN ('mp_orders', 'mp_transactions', 'mp_adjustments', 'mp_webhook_events'))
     + (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
          AND TABLE_NAME = 'notifications' AND COLUMN_NAME = 'type' AND COLUMN_TYPE LIKE '%PAYMENT_ALERT%');
"@)
    if ($remains -ne 0) {
        throw 'PROTECCION V19: V20 esta aplicada (total o parcialmente). Revertir primero V20; no se ejecuto V19_90.'
    }
}

# Ejecuta un archivo .sql (el cliente se detiene en el primer error).
function Invoke-File([string]$relative) {
    $relative = $relative.Replace('\', '/')
    $file = Join-Path $db $relative
    if (-not (Test-Path $file)) { throw "No existe $file" }
    if ($relative -match '_90__rollback') {
        if (-not $IncludeRollbacks) { throw "Las reversas estan desactivadas (-IncludeRollbacks): $relative" }
        Assert-RollbackAllowed $relative
    }
    try { Invoke-Client 'corralon_it' $itPw "--batch -D $schema" ([IO.File]::ReadAllBytes($file)) }
    catch { throw "[$relative] $_" }
}

# Ejecuta SQL suelto (tambien por la entrada estandar: evita problemas de comillas).
function Invoke-Sql([string]$sql) {
    $bytes = (New-Object Text.UTF8Encoding($false)).GetBytes($sql)
    Invoke-Client 'corralon_it' $itPw "--batch --skip-column-names -D $schema" $bytes
}

function Step([string]$text) { Write-Host "`n== $text" }
function Ok([string]$text) { Write-Host "   OK: $text" }

# Controles de solo lectura: BLOQUEO, FALTANTE o ERROR detienen la prueba.
function Assert-Control([string]$relative) {
    $out = Invoke-File $relative
    if ($out -cmatch 'BLOQUEO|FALTANTE|(^|\t)ERROR') { Write-Host $out; throw "$relative informa problemas." }
    Ok "$relative sin observaciones"
}

# La sentencia debe ser rechazada con el codigo de error indicado; nunca se confirma.
function Assert-Rejected([string]$name, [string]$sql, [int]$code) {
    try { Invoke-Sql "START TRANSACTION; $sql ROLLBACK;" | Out-Null }
    catch {
        if ("$_" -notmatch "ERROR $code ") { throw "'$name': se esperaba el error $code y llego: $_" }
        Ok "rechazado ($code) $name"; return
    }
    throw "'$name': la base lo acepto y debia rechazarlo."
}
function Assert-Accepted([string]$name, [string]$sql) {
    Invoke-Sql "START TRANSACTION; $sql ROLLBACK;" | Out-Null
    Ok "aceptado $name"
}

# Foto de los datos: para cada tabla, sus columnas de ese momento y el contenido ordenado.
function Get-Snapshot {
    $columns = Invoke-Sql "SELECT TABLE_NAME, GROUP_CONCAT(CONCAT('``', COLUMN_NAME, '``') ORDER BY ORDINAL_POSITION) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() GROUP BY TABLE_NAME;"
    $snapshot = @{}
    foreach ($line in ($columns -split "`n" | Where-Object { $_ })) {
        $table, $list = $line.Trim() -split "`t"
        $snapshot[$table] = @{ Columns = $list; Rows = Get-Rows $table $list }
    }
    return $snapshot
}
function Get-Rows([string]$table, [string]$list) {
    ((Invoke-Sql "SELECT $list FROM ``$table``;") -split "`n" | ForEach-Object { $_.TrimEnd() } | Sort-Object) -join "`n"
}
# Las filas y columnas que existian antes siguen iguales (las columnas nuevas no cuentan).
function Assert-DataKept($before, [string]$label) {
    foreach ($table in $before.Keys) {
        if ((Get-Rows $table $before[$table].Columns) -cne $before[$table].Rows) {
            throw "$label modifico datos previos de la tabla $table."
        }
    }
    Ok "$label conserva los datos previos ($($before.Count) tablas)"
}

# Estructura completa (columnas, indices, claves foraneas y CHECK) como texto comparable.
function Get-Structure {
    Invoke-Sql @"
SELECT 'col', TABLE_NAME, COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, IFNULL(COLUMN_DEFAULT,'-'), EXTRA FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() ORDER BY 2, 3;
SELECT 'idx', TABLE_NAME, INDEX_NAME, NON_UNIQUE, SEQ_IN_INDEX, IFNULL(COLUMN_NAME, EXPRESSION) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() ORDER BY 2, 3, 5;
SELECT 'fk', TABLE_NAME, CONSTRAINT_NAME, REFERENCED_TABLE_NAME, DELETE_RULE FROM information_schema.REFERENTIAL_CONSTRAINTS WHERE CONSTRAINT_SCHEMA = DATABASE() ORDER BY 2, 3;
SELECT 'chk', t.TABLE_NAME, c.CONSTRAINT_NAME, c.CHECK_CLAUSE FROM information_schema.CHECK_CONSTRAINTS c JOIN information_schema.TABLE_CONSTRAINTS t ON t.CONSTRAINT_SCHEMA = c.CONSTRAINT_SCHEMA AND t.CONSTRAINT_NAME = c.CONSTRAINT_NAME WHERE c.CONSTRAINT_SCHEMA = DATABASE() ORDER BY 2, 3;
"@
}

# ddl-auto=validate con las entidades actuales.
function Test-Validate {
    $log = Join-Path $tmpDir 'verify-migrations-validate.log'
    $savedUrl = $env:IT_DB_URL
    $savedPassword = $env:IT_DB_PASSWORD
    $env:IT_DB_URL = "jdbc:mysql://127.0.0.1:$port/$schema"
    $env:IT_DB_PASSWORD = $itPw
    $previous = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
    try {
        Push-Location $repo
        & $mvn -B -ntp test '-Dtest=SchemaValidationTest' '-Dsurefire.failIfNoSpecifiedTests=false' *> $log
        $code = $LASTEXITCODE
        $text = Get-Content $log -Raw
        if ($code -eq 0) {
            if ($text -notmatch 'Tests run: 1, Failures: 0, Errors: 0') { throw "SchemaValidationTest no se ejecuto. Ver $log" }
            return 'PASA'
        }
        # Un fallo solo cuenta como control negativo si es Hibernate quien rechaza el esquema.
        $match = [regex]::Match($text, 'Schema.validation: [^\r\n\]]+')
        if (-not $match.Success) { throw "Maven fallo por un motivo ajeno al esquema. Ver $log" }
        return $match.Value
    } finally {
        Pop-Location
        $ErrorActionPreference = $previous
        $env:IT_DB_URL = $savedUrl; $env:IT_DB_PASSWORD = $savedPassword
    }
}
function Assert-ValidateFails([string]$label) {
    $result = Test-Validate
    if ($result -eq 'PASA') { throw "validate paso $label y debia fallar." }
    Ok "validate falla $label -> $result"
}
function Assert-ValidatePasses([string]$label) {
    $result = Test-Validate
    if ($result -ne 'PASA') { throw "validate falla $label -> $result" }
    Ok "validate pasa $label"
}

# ------------------------------------------------------------------------------------------------------------------
Step "0) Destino: 127.0.0.1:$port, esquema $schema"
$server = Invoke-Client 'root' $rootPw '--batch --skip-column-names -e "SELECT @@port, @@datadir, @@version"'
$serverPort, $dataDir, $version = $server.Trim() -split "`t"
if ([int]$serverPort -ne $port -or $dataDir -notmatch 'mysql-it') { throw "El servidor no es la instancia de pruebas: $server" }
Ok "puerto $serverPort, datos en $dataDir, MySQL $version"

# Un servidor que tenga bases de la aplicacion no es de pruebas.
$databases = (Invoke-Client 'root' $rootPw '--batch --skip-column-names -e "SHOW DATABASES"') -split "`n"
$forbidden = @($databases | Where-Object { @('vinoteca_bd', 'corralon_db', 'corralon_db_checktest') -contains $_.Trim() })
if ($forbidden.Count) { throw "El servidor tiene bases de desarrollo ($($forbidden -join ', ')): no se continua." }
Ok 'sin bases de desarrollo en el servidor'

# Una version posterior a V20 obliga a ampliar este script: no se deja sin verificar en silencio.
$uncovered = @(Get-ChildItem $db -Directory | Where-Object { $_.Name -match '^etapa(\d+)$' -and [int]$Matches[1] -gt 20 })
if ($uncovered.Count) { throw "Hay migraciones sin cubrir: $(($uncovered | ForEach-Object Name) -join ', ')." }
Ok 'no hay etapas posteriores a V20'

# Permisos para el usuario de pruebas en las direcciones desde las que ya existe.
$userHosts = @((Invoke-Client 'root' $rootPw '--batch --skip-column-names -e "SELECT host FROM mysql.user WHERE user=''corralon_it''"') -split "`n" | Where-Object { $_.Trim() })
if (-not $userHosts.Count) { throw "No existe el usuario de pruebas 'corralon_it' en el servidor." }
$grants = ($userHosts | ForEach-Object { "GRANT ALL PRIVILEGES ON $schema.* TO 'corralon_it'@'$($_.Trim())';" }) -join ' '
$setup = "DROP DATABASE IF EXISTS $schema; CREATE DATABASE $schema CHARACTER SET utf8mb4; $grants"
Invoke-Client 'root' $rootPw '--batch' ([Text.Encoding]::ASCII.GetBytes($setup)) | Out-Null
Ok "esquema $schema recreado vacio"

# ------------------------------------------------------------------------------------------------------------------
Step '1) Estado previo: linea base + datos de ejemplo + V2 a V12'
Invoke-File 'etapa2\baseline\V1__baseline_reconstruida.sql' | Out-Null
Invoke-File 'etapa2\baseline\V1_seed_datos_legacy.sql' | Out-Null
# Columna heredada que tiene la base de desarrollo y la linea base no trae (igual que verify-schema.ps1).
Invoke-Sql 'ALTER TABLE role_permits ADD COLUMN permits_id BIGINT NOT NULL;' | Out-Null
$previousScripts = @(
    'etapa2\V2_01__orders_checkout.sql', 'etapa2\V2_02__orders_delivery_snapshot.sql', 'etapa2\V2_03__order_items_snapshot.sql',
    'etapa2\V2_04__stock_movements_traceability.sql', 'etapa2\V2_05__integrity_constraints.sql',
    'etapa2\V2_06A__opt_orders_idempotency_pair.sql', 'etapa2\V2_06B__opt_orders_cancelled_coherence.sql',
    'etapa2\V2_06C__opt_orders_cancellation_reason.sql', 'etapa2\V2_06D__opt_stock_movements_resulting_stock.sql',
    'etapa3\V3_01__email_verification.sql', 'etapa4\V4_01__birth_date.sql', 'etapa5\V5_01__cart_transfers.sql',
    'etapa6\V6_01__order_price_history.sql', 'etapa7\V7_01__campaigns_promotions.sql', 'etapa8\V8_01__campaign_email_on_publish.sql',
    'etapa9\V9_01__cloudinary_columns.sql', 'etapa9\V9_02__cloudinary_pending_deletions.sql',
    'etapa10\V10_01__address_location.sql', 'etapa10\V10_02__order_delivery_location.sql',
    'etapa11\V11_01__variant_costs.sql', 'etapa11\V11_02__movement_costs.sql', 'etapa11\V11_03__order_item_costs.sql',
    'etapa11\V11_04__cost_permit.sql', 'etapa11\V11_05__estimated_initial_costs.sql',
    'etapa12\V12_01__payment_approval.sql', 'etapa12\V12_02__sales_snapshots.sql', 'etapa12\V12_03__creation_dates.sql',
    'etapa12\V12_04__stock_settings.sql', 'etapa12\V12_05__inventory_snapshots.sql', 'etapa12\V12_06__stats_permit.sql',
    'etapa12\V12_07__historical_data.sql')
foreach ($script in $previousScripts) { Invoke-File $script | Out-Null }
Ok "$($previousScripts.Count) scripts de V2 a V12 aplicados"

# Datos ficticios para que las huellas y las reversas tengan filas reales que proteger.
Invoke-Sql @"
INSERT INTO role_entity (id, role) VALUES (1, 'ROLE_ADMIN');
INSERT INTO permit_entity (id, permit) VALUES (1, 'PAYMENT_READ');
INSERT INTO role_permits (role_id, permit_id) VALUES (1, 1);
INSERT INTO payments (id, external_id, amount, created_at, order_id, payment_method, status)
VALUES (2, UNHEX(REPLACE(UUID(),'-','')), 2800.00, NOW(6), 2, 'TRANSFER', 'PENDING');
INSERT INTO notifications (id, external_id, is_read, sent, created_at, user_id, message, type)
VALUES (1, UNHEX(REPLACE(UUID(),'-','')), b'0', b'1', NOW(6), 1, 'Aviso previo', 'ORDER_CREATED');
"@ | Out-Null
Ok 'datos ficticios cargados'
Assert-ValidateFails 'antes de V14 (estado V12)'
$structureV12 = Get-Structure

# ------------------------------------------------------------------------------------------------------------------
Step '2) V14: permiso PAYMENT_CONFIRM'
Assert-Control 'etapa14\V14_00__prevalidacion.sql'
$before = Get-Snapshot
Invoke-File 'etapa14\V14_01__payment_confirm_permit.sql' | Out-Null
Invoke-File 'etapa14\V14_01__payment_confirm_permit.sql' | Out-Null
Ok 'V14_01 aplicada dos veces (reejecutable)'
Assert-DataKept $before 'V14'
Assert-Control 'etapa14\V14_99__postvalidacion.sql'
Assert-Accepted 'permiso PAYMENT_CONFIRM' "INSERT INTO permit_entity (permit) VALUES ('PAYMENT_CONFIRM');"
Assert-Rejected 'permiso inexistente' "INSERT INTO permit_entity (permit) VALUES ('NO_EXISTE');" 1265
Invoke-Sql "INSERT INTO permit_entity (id, permit) VALUES (2, 'PAYMENT_CONFIRM'); INSERT INTO role_permits (role_id, permit_id) VALUES (1, 2);" | Out-Null

Step '3) V15: datos de transferencia'
Assert-Control 'etapa15\V15_00__prevalidacion.sql'
$before = Get-Snapshot
Invoke-File 'etapa15\V15_01__transfer_settings.sql' | Out-Null
Assert-DataKept $before 'V15'
Assert-Control 'etapa15\V15_99__postvalidacion.sql'
$account = "INSERT INTO transfer_settings (id, holder, bank, cbu, alias, whatsapp) VALUES"
Assert-Accepted 'cuenta valida' "$account (1, 'T', 'B', '0000000000000000000000', 'a.b', '1');"
Assert-Rejected 'segunda configuracion' "$account (2, 'T', 'B', '0000000000000000000000', 'a.b', '1');" 3819
Assert-Rejected 'CBU con letras' "$account (1, 'T', 'B', 'abc', 'a.b', '1');" 3819

Step '4) V16: aviso y baja de transferencias'
Assert-Control 'etapa16\V16_00__prevalidacion.sql'
$before = Get-Snapshot
Invoke-File 'etapa16\V16_01__transfer_declaration.sql' | Out-Null
Assert-DataKept $before 'V16'
Assert-Control 'etapa16\V16_99__postvalidacion.sql'

Step '5) V17: revisiones de pago y avisos por pedido'
Assert-Control 'etapa17\V17_00__prevalidacion.sql'
$before = Get-Snapshot
Invoke-File 'etapa17\V17_01__payment_reviews_and_notifications.sql' | Out-Null
Assert-DataKept $before 'V17'
Assert-Control 'etapa17\V17_99__postvalidacion.sql'
$review = "INSERT INTO payment_reviews (payment_id, decision, reason, reviewer_user_id, reviewer_name, reviewed_at) VALUES"
$notice = "INSERT INTO notifications (external_id, is_read, sent, created_at, user_id, message, type, order_id) VALUES (UNHEX(REPLACE(UUID(),'-','')), b'0', b'0', NOW(6), 1, 'm',"
Assert-Accepted 'revision confirmada' "$review (2, 'CONFIRMED', NULL, 1, 'r', NOW(6));"
Assert-Rejected 'rechazo sin motivo' "$review (2, 'REJECTED', '  ', 1, 'r', NOW(6));" 3819
Assert-Rejected 'decision desconocida' "$review (2, 'OTRA', 'x', 1, 'r', NOW(6));" 3819
Assert-Rejected 'revision de pago inexistente' "$review (999, 'CONFIRMED', NULL, 1, 'r', NOW(6));" 1452
Assert-Rejected 'aviso de pedido inexistente' "$notice 'ORDER_CREATED', 999);" 1452
Assert-Rejected 'aviso repetido (usuario, tipo, pedido)' "$notice 'ORDER_CREATED', 1); $notice 'ORDER_CREATED', 1);" 1062

Step '6) V18: cancelaciones en el historial'
Assert-Control 'etapa18\V18_00__prevalidacion.sql'
$before = Get-Snapshot
Invoke-File 'etapa18\V18_01__payment_review_cancellations.sql' | Out-Null
Assert-DataKept $before 'V18'
Assert-Control 'etapa18\V18_99__postvalidacion.sql'
Assert-Accepted 'cancelacion con motivo' "$review (2, 'CANCELLED', 'x', 1, 'r', NOW(6));"
Assert-Rejected 'cancelacion sin motivo' "$review (2, 'CANCELLED', NULL, 1, 'r', NOW(6));" 3819
Assert-Rejected 'dos cancelaciones del mismo pago' "$review (2, 'CANCELLED', 'x', 1, 'r', NOW(6)); $review (2, 'CANCELLED', 'y', 1, 'r', NOW(6));" 1062
Assert-Accepted 'dos confirmaciones del mismo pago' "$review (2, 'CONFIRMED', NULL, 1, 'r', NOW(6)); $review (2, 'CONFIRMED', NULL, 1, 'r', NOW(6));"

Step '7) V19: avisos para clientes'
Assert-Control 'etapa19\V19_00__prevalidacion.sql'
$before = Get-Snapshot
Invoke-File 'etapa19\V19_01__customer_notifications.sql' | Out-Null
Assert-DataKept $before 'V19'
Assert-Control 'etapa19\V19_99__postvalidacion.sql'
$event = "INSERT INTO notifications (external_id, is_read, sent, created_at, user_id, message, type, order_id, event_seq) VALUES (UNHEX(REPLACE(UUID(),'-','')), b'0', b'0', NOW(6), 1,"
Assert-Accepted 'mensaje de 600 y tipo nuevo' "$event REPEAT('a', 600), 'PURCHASE_CONFIRMED', 1, 0);"
Assert-Rejected 'mensaje de 601' "$event REPEAT('a', 601), 'PURCHASE_CONFIRMED', 1, 0);" 1406
Assert-Accepted 'mismo aviso con otra secuencia' "$event 'm', 'PAYMENT_REJECTED', 1, 0); $event 'm', 'PAYMENT_REJECTED', 1, 1);"
Assert-Rejected 'mismo aviso y secuencia' "$event 'm', 'PAYMENT_REJECTED', 1, 0); $event 'm', 'PAYMENT_REJECTED', 1, 0);" 1062
Assert-ValidateFails 'con V19 y sin V20'

Step '8) V20: tablas de Mercado Pago'
Assert-Control 'etapa20\V20_00__prevalidacion.sql'
$before = Get-Snapshot
Invoke-File 'etapa20\V20_01__mercadopago_orders.sql' | Out-Null
Assert-DataKept $before 'V20'
Assert-Control 'etapa20\V20_99__postvalidacion.sql'
function New-MpOrder([string]$external, [string]$status, [string]$amount = '10', [string]$currency = 'ARS', [string]$payment = '2') {
    "INSERT INTO mp_orders (external_id, payment_id, status, amount, currency, external_reference, expiration_time, expires_at, mp_expires_at, created_at, updated_at) VALUES (UNHEX(MD5('$external')), $payment, '$status', $amount, '$currency', 'r', 'P1D', NOW(6), NOW(6), NOW(6), NOW(6));"
}
Assert-Accepted 'order activa y otra reemplazada' ((New-MpOrder 'a' 'READY') + (New-MpOrder 'b' 'SUPERSEDED'))
Assert-Rejected 'dos orders activas del mismo pago' ((New-MpOrder 'a' 'READY') + (New-MpOrder 'b' 'CREATING')) 1062
Assert-Rejected 'identificador externo repetido' ((New-MpOrder 'a' 'FAILED') + (New-MpOrder 'a' 'FAILED')) 1062
Assert-Rejected 'estado desconocido' (New-MpOrder 'a' 'OTRO') 3819
Assert-Rejected 'importe cero' (New-MpOrder 'a' 'READY' '0') 3819
Assert-Rejected 'moneda distinta de ARS' (New-MpOrder 'a' 'READY' '10' 'USD') 3819
Assert-Rejected 'order de pago inexistente' (New-MpOrder 'a' 'READY' '10' 'ARS' '999') 1452
$adjust = "INSERT INTO mp_adjustments (payment_id, kind, mp_adjustment_id, status, created_at, updated_at) VALUES"
Assert-Rejected 'ajuste de tipo desconocido' "$adjust (2, 'OTRO', '1', 's', NOW(6), NOW(6));" 3819
Assert-Rejected 'ajuste repetido' "$adjust (2, 'REFUND', '1', 's', NOW(6), NOW(6)); $adjust (2, 'REFUND', '1', 's', NOW(6), NOW(6));" 1062
Assert-Accepted 'aviso PAYMENT_ALERT' "$event 'm', 'PAYMENT_ALERT', 1, 0);"
Assert-ValidatePasses 'con V14 a V20'
$structureV20 = Get-Structure
if ($StructureDump) {
    $env:MYSQL_PWD = $itPw
    try {
        & (Find-Client 'mysqldump') --no-defaults --protocol=TCP --host=127.0.0.1 --port=$port --user=corralon_it `
            --default-character-set=utf8mb4 --no-data --skip-comments --no-tablespaces "--result-file=$StructureDump" $schema
        if ($LASTEXITCODE -ne 0) { throw 'mysqldump fallo.' }
    } finally { $env:MYSQL_PWD = $null }
    Ok "estructura final volcada en $StructureDump"
}

# Con V20 aplicada la proteccion tiene que negarse a revertir V19. Solo se consulta: no se ejecuta ninguna reversa.
$blocked = $null
try { Assert-RollbackAllowed 'etapa19/V19_90__rollback.sql' } catch { $blocked = "$_" }
if ($blocked -notmatch 'PROTECCION V19') { throw "La proteccion de V19 no se activo con V20 aplicada: $blocked" }
Ok 'proteccion de V19 activa mientras V20 esta aplicada'

if (-not $IncludeRollbacks) {
    Write-Host "`nVERIFICACION V14-V20 COMPLETA (sin reversas). Unico esquema modificado: $schema (127.0.0.1:$port)."
    return
}

# ------------------------------------------------------------------------------------------------------------------
# Reversas de V20 a V14. Primero se cargan datos propios de cada version: la reversa debe negarse sin tocar nada.
Step '9) Reversas: guardas con datos y reversion sin ellos'
function Assert-Guard([string]$relative) {
    $structure = Get-Structure
    $data = Get-Snapshot
    $stopped = $null
    try { Invoke-File $relative | Out-Null } catch { $stopped = "$_" }
    if (-not $stopped) { throw "$relative no se detuvo con datos cargados." }
    if ($stopped -notmatch 'ERROR 1644 ') { throw "$relative fallo por otro motivo: $stopped" }
    if ((Get-Structure) -cne $structure) { throw "$relative se detuvo pero cambio la estructura." }
    Assert-DataKept $data "$relative detenida"
}
function Assert-Revert([string]$relative) {
    $data = Get-Snapshot
    Invoke-File $relative | Out-Null
    Ok "$relative aplicada"
}

# Fuera de orden y con confirmacion de borrado: la proteccion debe frenar V19_90 antes de tocar un solo dato.
Invoke-Sql "$event 'compra', 'PURCHASE_CONFIRMED', 1, 0); $event 'alerta', 'PAYMENT_ALERT', 1, 0);" | Out-Null
$structure = Get-Structure
$data = Get-Snapshot
$blocked = $null
try { Invoke-File 'etapa19/V19_90__rollback.sql' | Out-Null } catch { $blocked = "$_" }
if ($blocked -notmatch 'PROTECCION V19') { throw "V19_90 no fue frenada por la proteccion: $blocked" }
if ((Get-Structure) -cne $structure) { throw 'La estructura cambio pese a la proteccion de V19.' }
Assert-DataKept $data 'V19_90 bloqueada por la proteccion'
Invoke-Sql "DELETE FROM notifications WHERE type IN ('PURCHASE_CONFIRMED', 'PAYMENT_ALERT');" | Out-Null

$original = Get-Snapshot

Invoke-Sql ((New-MpOrder 'guard' 'FAILED')) | Out-Null
Assert-Guard 'etapa20\V20_90__rollback.sql'
Invoke-Sql 'DELETE FROM mp_orders;' | Out-Null
Assert-Revert 'etapa20\V20_90__rollback.sql'

Invoke-Sql "$event 'm', 'PURCHASE_CONFIRMED', 1, 0);" | Out-Null
Assert-Guard 'etapa19\V19_90__rollback.sql'
Invoke-Sql "DELETE FROM notifications WHERE type = 'PURCHASE_CONFIRMED';" | Out-Null
Assert-Revert 'etapa19\V19_90__rollback.sql'

Invoke-Sql "$review (2, 'CANCELLED', 'x', 1, 'r', NOW(6));" | Out-Null
Assert-Guard 'etapa18\V18_90__rollback.sql'
Invoke-Sql 'DELETE FROM payment_reviews;' | Out-Null
Assert-Revert 'etapa18\V18_90__rollback.sql'

Invoke-Sql "$review (2, 'CONFIRMED', NULL, 1, 'r', NOW(6));" | Out-Null
Assert-Guard 'etapa17\V17_90__rollback.sql'
Invoke-Sql 'DELETE FROM payment_reviews;' | Out-Null
Assert-Revert 'etapa17\V17_90__rollback.sql'

Invoke-Sql 'UPDATE payments SET transfer_declared_at = NOW(6) WHERE id = 2;' | Out-Null
Assert-Guard 'etapa16\V16_90__rollback.sql'
Invoke-Sql 'UPDATE payments SET transfer_declared_at = NULL WHERE id = 2;' | Out-Null
Assert-Revert 'etapa16\V16_90__rollback.sql'

Invoke-Sql "$account (1, 'T', 'B', '0000000000000000000000', 'a.b', '1');" | Out-Null
Assert-Guard 'etapa15\V15_90__rollback.sql'
Invoke-Sql 'DELETE FROM transfer_settings;' | Out-Null
Assert-Revert 'etapa15\V15_90__rollback.sql'

# V14_90 no tiene guarda: quita el permiso y sus asignaciones. Los demas permisos (la validacion que pasa arranca la
# aplicacion, que carga roles y permisos) tienen que quedar igual.
$others = @"
SELECT CONCAT_WS('|', 'permiso', id, permit) FROM permit_entity WHERE permit <> 'PAYMENT_CONFIRM' ORDER BY id;
SELECT CONCAT_WS('|', 'asignacion', rp.role_id, rp.permit_id) FROM role_permits rp JOIN permit_entity p ON p.id = rp.permit_id
 WHERE p.permit <> 'PAYMENT_CONFIRM' ORDER BY rp.role_id, rp.permit_id;
"@
$othersBefore = Invoke-Sql $others
Assert-Revert 'etapa14\V14_90__rollback.sql'
if ((Invoke-Sql $others) -cne $othersBefore) { throw 'V14_90 cambio otros permisos o asignaciones.' }
$left = (Invoke-Sql "SELECT (SELECT COUNT(*) FROM permit_entity WHERE permit = 'PAYMENT_CONFIRM') + (SELECT COUNT(*) FROM role_permits rp LEFT JOIN permit_entity p ON p.id = rp.permit_id WHERE p.id IS NULL);").Trim()
if ($left -ne '0') { throw "V14_90 dejo el permiso o asignaciones huerfanas ($left)." }
Ok 'V14_90 quito solo PAYMENT_CONFIRM y sus asignaciones'

Step '10) Despues de revertir: estructura y datos como en V12'
$structureReverted = Get-Structure
if ($structureReverted -cne $structureV12) {
    Compare-Object ($structureV12 -split "`n") ($structureReverted -split "`n") -CaseSensitive |
        ForEach-Object { Write-Host "   $($_.SideIndicator) $($_.InputObject)" }
    throw 'La estructura revertida difiere de la previa a V14.'
}
Ok 'estructura identica a la previa a V14'
# Datos previos de las tablas que siguen existiendo, solo con las columnas de V12 (permisos ya verificados).
foreach ($table in 'users', 'orders', 'order_items', 'payments', 'notifications', 'products', 'product_variants', 'stock_movements') {
    $columns = (Invoke-Sql "SELECT GROUP_CONCAT(CONCAT('``', COLUMN_NAME, '``') ORDER BY ORDINAL_POSITION) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = '$table';").Trim()
    $names = $columns -split ','
    $old = $original[$table].Columns -split ','
    $keep = @($old | ForEach-Object { $i = [array]::IndexOf($old, $_); if ($names -ccontains $_) { $i } })
    $expected = ($original[$table].Rows -split "`n" | Where-Object { $_ } | ForEach-Object {
        $cells = $_ -split "`t"; ($keep | ForEach-Object { $cells[$_] }) -join "`t" } | Sort-Object) -join "`n"
    $projection = ($keep | ForEach-Object { $old[$_] }) -join ','
    if ((Get-Rows $table $projection) -cne $expected) { throw "Tras las reversas cambiaron los datos de $table." }
}
Ok 'datos previos intactos despues de las reversas'
Assert-ValidateFails 'tras revertir'

Step '11) Reaplicacion de V14 a V20'
foreach ($script in 'etapa14\V14_01__payment_confirm_permit.sql', 'etapa15\V15_01__transfer_settings.sql',
        'etapa16\V16_01__transfer_declaration.sql', 'etapa17\V17_01__payment_reviews_and_notifications.sql',
        'etapa18\V18_01__payment_review_cancellations.sql', 'etapa19\V19_01__customer_notifications.sql',
        'etapa20\V20_01__mercadopago_orders.sql') { Invoke-File $script | Out-Null }
$structureAgain = Get-Structure
if ($structureAgain -cne $structureV20) {
    Compare-Object ($structureV20 -split "`n") ($structureAgain -split "`n") -CaseSensitive |
        ForEach-Object { Write-Host "   $($_.SideIndicator) $($_.InputObject)" }
    throw 'La estructura reaplicada difiere de la primera aplicacion.'
}
Ok 'estructura identica a la de la primera aplicacion'
Assert-ValidatePasses 'tras reaplicar'

Write-Host "`nVERIFICACION V14-V20 COMPLETA. Unico esquema modificado: $schema (127.0.0.1:$port)."
