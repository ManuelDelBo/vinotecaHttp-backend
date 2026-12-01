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
    4c. Aplica etapa4 (V4_01 y V4_99: fecha de nacimiento, con backfill ficticio) y comprueba que
        el resto de las columnas de users no cambia.
    4d. Aplica etapa5 (V5_01 y V5_99: tabla cart_transfers, idempotencia de la transferencia del carrito
        de invitado) y comprueba que no cambia ningun dato de users.
    4e. Aplica etapa6 (V6_01 y V6_99: historial de precios y descuentos en los pedidos), comprueba que
        no cambia ningun dato de orders y order_items (los pedidos historicos quedan con las columnas
        nuevas en NULL) y ejercita los CHECK: aceptan los pedidos historicos y los desgloses coherentes
        (incluido 2x1) y rechazan los incoherentes.
    5. Comprueba que, CON los scripts, ddl-auto=validate PASA con las entidades actuales.
    6. Prueba V6_90, V5_90, V4_90, V3_90 y V2_90 (rollbacks) en el mismo esquema y vuelve a aplicar todo.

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
$sql4Dir = Join-Path $PSScriptRoot '..\db\manual\etapa4' | Resolve-Path
$sql5Dir = Join-Path $PSScriptRoot '..\db\manual\etapa5' | Resolve-Path
$sql6Dir = Join-Path $PSScriptRoot '..\db\manual\etapa6' | Resolve-Path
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

Write-Host '   Control negativo: con etapa2 y etapa3 pero SIN etapa4, validate debe seguir fallando (falta birth_date)'
$script:lastLog = Join-Path $env:TEMP 'verify-schema-sin-etapa4.log'
if ((Invoke-SchemaTest) -eq 0) { throw 'Sin etapa4 validate paso: las entidades no estan exigiendo birth_date.' }
Write-Host '   OK: validate falla sin etapa4'

Write-Host '4c) Scripts V4 (fecha de nacimiento)'
# Huella de TODAS las columnas de users salvo birth_date, antes y despues: V4_01 no debe tocar nada mas.
$fingerprintQuery = "SET SESSION group_concat_max_len = 10000000; SELECT MD5(GROUP_CONCAT(CONCAT_WS('|', id, email, name, last_name, password, active+0, created_at, IFNULL(email_verified_at, 'NULL'), HEX(external_id)) ORDER BY id SEPARATOR ';')) AS huella, COUNT(*) AS usuarios FROM ${schema}.users;"
$before4 = Invoke-Mysql $itPw 'corralon_it' $schema $null $fingerprintQuery | Out-String
Invoke-Mysql $itPw 'corralon_it' $schema (Join-Path $sql4Dir 'V4_01__birth_date.sql') $null | Out-Null
$after4 = Invoke-Mysql $itPw 'corralon_it' $schema $null $fingerprintQuery | Out-String
if ($before4 -ne $after4) { Write-Host $before4; Write-Host $after4; throw 'V4_01 modifico columnas de users distintas de birth_date.' }
Write-Host '   OK: el resto de las columnas de users no cambio'
$post4 = Invoke-Mysql $itPw 'corralon_it' $schema (Join-Path $sql4Dir 'V4_99__postvalidacion.sql') $null | Out-String
if ($post4 -match 'FALTANTE|ERROR') { Write-Host $post4; throw 'V4_99 informa objetos FALTANTES, usuarios sin fecha o menores de edad.' }
$distinct = Invoke-Mysql $itPw 'corralon_it' $schema $null "SELECT COUNT(DISTINCT birth_date) AS fechas, MIN(birth_date) = DATE_SUB(CURDATE(), INTERVAL 18 YEAR) AS es_hoy_menos_18 FROM ${schema}.users;" | Out-String
if ($distinct -notmatch '\|\s+1\s+\|\s+1\s+\|') { Write-Host $distinct; throw 'Los usuarios existentes no comparten una unica fecha igual a hoy menos 18 anios.' }
Write-Host '   OK: V4_99 sin faltantes; todos los usuarios existentes quedaron con la misma fecha (hoy menos 18 anios)'

Write-Host '   Control negativo: con etapa2, etapa3 y etapa4 pero SIN etapa5, validate debe seguir fallando (falta cart_transfers)'
$script:lastLog = Join-Path $env:TEMP 'verify-schema-sin-etapa5.log'
if ((Invoke-SchemaTest) -eq 0) { throw 'Sin etapa5 validate paso: las entidades no estan exigiendo cart_transfers.' }
Write-Host '   OK: validate falla sin etapa5'

Write-Host '4d) Scripts V5 (transferencia del carrito de invitado)'
# V5_01 solo CREA una tabla: la huella de users (y el conteo de carritos) debe quedar igual.
$usersBefore5 = Invoke-Mysql $itPw 'corralon_it' $schema $null $fingerprintQuery | Out-String
$cartsBefore5 = Invoke-Mysql $itPw 'corralon_it' $schema $null "SELECT (SELECT COUNT(*) FROM ${schema}.carts) AS carritos, (SELECT COUNT(*) FROM ${schema}.cart_items) AS items;" | Out-String
Invoke-Mysql $itPw 'corralon_it' $schema (Join-Path $sql5Dir 'V5_01__cart_transfers.sql') $null | Out-Null
$usersAfter5 = Invoke-Mysql $itPw 'corralon_it' $schema $null $fingerprintQuery | Out-String
$cartsAfter5 = Invoke-Mysql $itPw 'corralon_it' $schema $null "SELECT (SELECT COUNT(*) FROM ${schema}.carts) AS carritos, (SELECT COUNT(*) FROM ${schema}.cart_items) AS items;" | Out-String
if ($usersBefore5 -ne $usersAfter5 -or $cartsBefore5 -ne $cartsAfter5) { throw 'V5_01 modifico datos existentes (users, carts o cart_items).' }
Write-Host '   OK: V5_01 no modifico ningun dato existente'
$post5 = Invoke-Mysql $itPw 'corralon_it' $schema (Join-Path $sql5Dir 'V5_99__postvalidacion.sql') $null | Out-String
if ($post5 -match 'FALTANTE|ERROR') { Write-Host $post5; throw 'V5_99 informa objetos FALTANTES.' }
Write-Host '   OK: V5_99 sin faltantes (tabla, columnas, clave unica y clave foranea)'

Write-Host '   Control negativo: con etapa2 a etapa5 pero SIN etapa6, validate debe seguir fallando (faltan las columnas del desglose)'
$script:lastLog = Join-Path $env:TEMP 'verify-schema-sin-etapa6.log'
if ((Invoke-SchemaTest) -eq 0) { throw 'Sin etapa6 validate paso: las entidades no estan exigiendo el desglose de precios.' }
Write-Host '   OK: validate falla sin etapa6'

Write-Host '4e) Scripts V6 (historial de precios y descuentos en los pedidos)'
# Huella de TODAS las columnas previas de orders y order_items: V6_01 no debe tocar ningun dato.
function Get-OrdersFingerprint {
    $newColumns = "'original_unit_price','discount_amount','price_source','promotion_id','promotion_name_snapshot','promotion_detail_snapshot','items_original_total','promotions_discount_total'"
    $cols = @{}
    foreach ($t in 'orders', 'order_items') {
        $list = Invoke-Mysql $itPw 'corralon_it' $schema $null "SELECT GROUP_CONCAT(CONCAT('IFNULL(CAST(', COLUMN_NAME, ' AS CHAR),''NULL'')') ORDER BY ORDINAL_POSITION SEPARATOR ',') FROM information_schema.COLUMNS WHERE TABLE_SCHEMA='$schema' AND TABLE_NAME='$t' AND COLUMN_NAME NOT IN ($newColumns);"
        $cols[$t] = (($list | Out-String) -split "`n" | Where-Object { $_ -match '^\|\s*IFNULL' } | Select-Object -First 1).Trim(' ', '|', "`r")
    }
    return (Invoke-Mysql $itPw 'corralon_it' $schema $null "USE $schema; SET SESSION group_concat_max_len = 100000000; SELECT (SELECT MD5(GROUP_CONCAT(CONCAT_WS('|', $($cols['orders'])) ORDER BY id SEPARATOR ';')) FROM orders) AS huella_orders, (SELECT MD5(GROUP_CONCAT(CONCAT_WS('|', $($cols['order_items'])) ORDER BY id SEPARATOR ';')) FROM order_items) AS huella_order_items, (SELECT COUNT(*) FROM orders) AS pedidos, (SELECT COUNT(*) FROM order_items) AS items;") | Out-String
}
$ordersBefore6 = Get-OrdersFingerprint
Invoke-Mysql $itPw 'corralon_it' $schema (Join-Path $sql6Dir 'V6_01__order_price_history.sql') $null | Out-Null
$ordersAfter6 = Get-OrdersFingerprint
if ($ordersBefore6 -ne $ordersAfter6) { Write-Host $ordersBefore6; Write-Host $ordersAfter6; throw 'V6_01 modifico datos de orders u order_items.' }
Write-Host '   OK: V6_01 no modifico ninguna fila de orders ni de order_items'
$post6 = Invoke-Mysql $itPw 'corralon_it' $schema (Join-Path $sql6Dir 'V6_99__postvalidacion.sql') $null | Out-String
if ($post6 -match 'FALTANTE|ERROR') { Write-Host $post6; throw 'V6_99 informa objetos FALTANTES o datos incoherentes.' }
Write-Host '   OK: V6_99 sin faltantes ni incoherencias (columnas, CHECK y coherencia de importes)'
$legacy6 = Invoke-Mysql $itPw 'corralon_it' $schema $null "USE $schema; SELECT (SELECT COUNT(*) FROM order_items) AS items, (SELECT COUNT(*) FROM order_items WHERE original_unit_price IS NULL AND discount_amount IS NULL AND price_source IS NULL AND promotion_id IS NULL AND promotion_name_snapshot IS NULL AND promotion_detail_snapshot IS NULL) AS items_todo_null, (SELECT COUNT(*) FROM orders) AS pedidos, (SELECT COUNT(*) FROM orders WHERE items_original_total IS NULL AND promotions_discount_total IS NULL) AS pedidos_todo_null;" | Out-String
if ($legacy6 -notmatch '\|\s+(\d+)\s+\|\s+\1\s+\|\s+(\d+)\s+\|\s+\2\s+\|') { Write-Host $legacy6; throw 'Los pedidos historicos no quedaron con las columnas nuevas en NULL.' }
Write-Host '   OK: todos los pedidos e items historicos quedaron con las columnas nuevas en NULL'

# CHECK: cada prueba corre en una transaccion que no se confirma. Se toma un item existente como base.
if (((Invoke-Mysql $itPw 'corralon_it' $schema $null "USE $schema; SELECT COUNT(*) AS items FROM order_items;") | Out-String) -match '\|\s+0\s+\|') {
    throw 'La linea base no tiene items de pedido para probar los CHECK.'
}
function Test-Check([string]$name, [string]$sql, [bool]$mustBeRejected) {
    $rejected = $false
    try {
        Invoke-Mysql $itPw 'corralon_it' $schema $null "USE $schema; START TRANSACTION; $sql ROLLBACK;" | Out-Null
    } catch {
        if ("$_" -match '3819|Check constraint') { $rejected = $true } else { throw }
    }
    if ($rejected -ne $mustBeRejected) { throw "CHECK: la prueba '$name' esperaba " + $(if ($mustBeRejected) { 'RECHAZO' } else { 'ACEPTACION' }) }
    Write-Host ("   OK: " + $(if ($mustBeRejected) { 'rechazado ' } else { 'aceptado  ' }) + $name)
}
function New-Item6([string]$q, [string]$sub, [string]$unit, [string]$orig, [string]$disc, [string]$src, [string]$name, [string]$det) {
    "INSERT INTO order_items (quantity, subtotal, unit_price, order_id, product_variant_id, external_id, original_unit_price, discount_amount, price_source, promotion_name_snapshot, promotion_detail_snapshot) SELECT $q, $sub, $unit, order_id, product_variant_id, UNHEX(REPLACE(UUID(),'-','')), $orig, $disc, $src, $name, $det FROM order_items ORDER BY id LIMIT 1;"
}
$firstOrder = "SET @o := (SELECT order_id FROM order_items ORDER BY id LIMIT 1);"
Test-Check 'item historico (todo NULL): se puede actualizar otra columna' "UPDATE order_items SET quantity = quantity ORDER BY id LIMIT 1;" $false
Test-Check '2x1 de 3 x 10000: lista 10000, descuento 10000, subtotal 20000 (unit_price 6666.67 no interviene)' (New-Item6 3 20000.00 6666.67 10000.00 10000.00 "'PROMOTION'" "'Fin de semana'" "'2x1'") $false
Test-Check 'mayorista: 5 x 10000, descuento 7500, subtotal 42500' (New-Item6 5 42500.00 8500.00 10000.00 7500.00 "'WHOLESALE'" 'NULL' 'NULL') $false
Test-Check 'subtotal 20000.01 (= unit_price x cantidad)' (New-Item6 3 20000.01 6666.67 10000.00 10000.00 "'PROMOTION'" "'Fin de semana'" "'2x1'") $true
Test-Check 'desglose parcial (solo precio original)' (New-Item6 2 20000.00 10000.00 10000.00 NULL NULL NULL NULL) $true
Test-Check 'origen NULL con el resto completo (el NULL no cuela)' (New-Item6 3 20000.00 6666.67 10000.00 10000.00 NULL NULL NULL) $true
Test-Check 'descuento negativo' (New-Item6 1 10100.00 10100.00 10000.00 -100.00 "'RETAIL'" NULL NULL) $true
Test-Check 'origen invalido (COUPON)' (New-Item6 1 10000.00 10000.00 10000.00 0.00 "'COUPON'" NULL NULL) $true
Test-Check 'PROMOTION sin nombre' (New-Item6 3 20000.00 6666.67 10000.00 10000.00 "'PROMOTION'" NULL "'2x1'") $true
Test-Check 'WHOLESALE con nombre de promocion' (New-Item6 5 42500.00 8500.00 10000.00 7500.00 "'WHOLESALE'" "'Fin de semana'" NULL) $true
Test-Check 'orders: total + descuento = lista' "$firstOrder UPDATE orders SET items_original_total = total + 100.00, promotions_discount_total = 100.00 WHERE id = @o;" $false
Test-Check 'orders: desglose que no cierra' "$firstOrder UPDATE orders SET items_original_total = total + 99.00, promotions_discount_total = 100.00 WHERE id = @o;" $true
Test-Check 'orders: solo una de las dos columnas' "$firstOrder UPDATE orders SET promotions_discount_total = 0.00 WHERE id = @o;" $true

Write-Host '5) ddl-auto=validate con las entidades actuales'
$script:lastLog = Join-Path $env:TEMP 'verify-schema-migrated.log'
if ((Invoke-SchemaTest) -ne 0) { throw "validate FALLA con el esquema migrado. Ver $script:lastLog" }
Write-Host '   OK: las entidades actuales son compatibles con el esquema migrado'

if (-not $SkipRollback) {
    Write-Host '6) Rollback V6_90, V5_90, V4_90, V3_90 y V2_90, y reaplicacion'
    Invoke-Mysql $itPw 'corralon_it' $schema (Join-Path $sql6Dir 'V6_90__rollback.sql') $null | Out-Null
    $ordersAfterRollback6 = Get-OrdersFingerprint
    if ($ordersBefore6 -ne $ordersAfterRollback6) { throw 'Tras V6_90 los datos de orders u order_items no coinciden con los previos a V6_01.' }
    Write-Host '   OK: V6_90 quito las columnas y los CHECK sin tocar los datos previos'
    Invoke-Mysql $itPw 'corralon_it' $schema (Join-Path $sql5Dir 'V5_90__rollback.sql') $null | Out-Null
    Invoke-Mysql $itPw 'corralon_it' $schema (Join-Path $sql4Dir 'V4_90__rollback.sql') $null | Out-Null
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
    Invoke-Mysql $itPw 'corralon_it' $schema (Join-Path $sql4Dir 'V4_01__birth_date.sql') $null | Out-Null
    Invoke-Mysql $itPw 'corralon_it' $schema (Join-Path $sql5Dir 'V5_01__cart_transfers.sql') $null | Out-Null
    Invoke-Mysql $itPw 'corralon_it' $schema (Join-Path $sql6Dir 'V6_01__order_price_history.sql') $null | Out-Null
    $script:lastLog = Join-Path $env:TEMP 'verify-schema-reapplied.log'
    if ((Invoke-SchemaTest) -ne 0) { throw "validate falla tras reaplicar. Ver $script:lastLog" }
    Write-Host '   OK: reaplicados, validate pasa'
}

Write-Host "`nVERIFICACION COMPLETA. Base de desarrollo: no utilizada."
