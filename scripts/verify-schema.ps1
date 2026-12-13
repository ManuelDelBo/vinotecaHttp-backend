<#
  Verifica los scripts SQL de db/manual/etapa2 en una base DESCARTABLE.

  Que hace, siempre en la instancia exclusiva de pruebas (127.0.0.1:3316) y en el
  esquema vinoteca_it_schema_test (nunca en la base de desarrollo):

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
    4f. Aplica etapa7 (V7_00, V7_01 y V7_99: campaigns, promotions, promotion_variants, FK de order_items y
        ENUM de permisos ampliado), comprueba que no cambia ningun dato de orders/order_items y ejercita los
        CHECK, la unicidad, la FK ON DELETE SET NULL y el ENUM. V7_90 se prueba en el paso 6.
    4g. Aplica etapa8 (V8_00, V8_01 y V8_99: casilla "enviar email al publicar" en campaigns; elimina las columnas del
        correo manual). Prueba la guarda contra perdida de datos, que las huellas no cambian fuera de campaigns y que la
        casilla queda desmarcada por defecto. V8_90 se prueba en el paso 6.
    4h. Aplica etapa9 (V9_00, V9_01 y V9_01_99: columnas de Cloudinary; V9_02 y V9_02_99: pendientes de eliminar).
        Antes comprueba que SIN etapa9 validate falla.
    4i. Aplica etapa10 (V10_00, V10_01, V10_02 y V10_99: ubicacion de direcciones y de la entrega de los pedidos). Antes
        comprueba que SIN etapa10 validate falla; despues, que los datos previos no cambian y que los CHECK rechazan lo
        incoherente.
    4j. Aplica etapa11 (V11_00 a V11_04 y V11_99: costos). Antes comprueba que SIN etapa11 validate falla; despues, que los
        datos y el stock no cambian y que las restricciones rechazan lo incoherente. V11_90 se prueba primero en el paso 6.
    5. Comprueba que, CON los scripts, ddl-auto=validate PASA con las entidades actuales.
    6. Prueba V6_90, V5_90, V4_90, V3_90 y V2_90 (rollbacks) en el mismo esquema y vuelve a aplicar todo.

  Requisitos: instancia activa (scripts\it-db.ps1 start) y Maven (MAVEN_CMD).
  Uso:  .\scripts\verify-schema.ps1
#>
param([switch]$SkipRollback)

$ErrorActionPreference = 'Stop'

$schema = 'vinoteca_it_schema_test'
$root   = Join-Path $env:USERPROFILE 'mysql-it'
$bin    = 'C:\Program Files\MySQL\MySQL Server 8.0\bin'
$mysql  = Join-Path $bin 'mysql.exe'
$sqlDir = Join-Path $PSScriptRoot '..\db\manual\etapa2' | Resolve-Path
$sql3Dir = Join-Path $PSScriptRoot '..\db\manual\etapa3' | Resolve-Path
$sql4Dir = Join-Path $PSScriptRoot '..\db\manual\etapa4' | Resolve-Path
$sql5Dir = Join-Path $PSScriptRoot '..\db\manual\etapa5' | Resolve-Path
$sql6Dir = Join-Path $PSScriptRoot '..\db\manual\etapa6' | Resolve-Path
$sql7Dir = Join-Path $PSScriptRoot '..\db\manual\etapa7' | Resolve-Path
$sql8Dir = Join-Path $PSScriptRoot '..\db\manual\etapa8' | Resolve-Path
$sql9Dir = Join-Path $PSScriptRoot '..\db\manual\etapa9' | Resolve-Path
$sql10Dir = Join-Path $PSScriptRoot '..\db\manual\etapa10' | Resolve-Path
$sql11Dir = Join-Path $PSScriptRoot '..\db\manual\etapa11' | Resolve-Path
$sql12Dir = Join-Path $PSScriptRoot '..\db\manual\etapa12' | Resolve-Path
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
        Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sqlDir $f) $null | Out-Null
    }
}

$core = 'V2_01__orders_checkout.sql', 'V2_02__orders_delivery_snapshot.sql', 'V2_03__order_items_snapshot.sql',
        'V2_04__stock_movements_traceability.sql', 'V2_05__integrity_constraints.sql'
$stage3 = 'V3_01__email_verification.sql'
$optional = 'V2_06A__opt_orders_idempotency_pair.sql', 'V2_06B__opt_orders_cancelled_coherence.sql',
            'V2_06C__opt_orders_cancellation_reason.sql', 'V2_06D__opt_stock_movements_resulting_stock.sql'

Write-Host "1) Recreando $schema (instancia exclusiva 127.0.0.1:3316)"
Invoke-Mysql $rootPw 'root' $null $null "DROP DATABASE IF EXISTS $schema; CREATE DATABASE $schema CHARACTER SET utf8mb4; GRANT ALL PRIVILEGES ON $schema.* TO 'vinoteca_it'@'127.0.0.1'; GRANT ALL PRIVILEGES ON $schema.* TO 'vinoteca_it'@'localhost';" | Out-Null

Write-Host '2) Linea base reconstruida + datos legados'
Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sqlDir 'baseline\V1__baseline_reconstruida.sql') $null | Out-Null
Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sqlDir 'baseline\V1_seed_datos_legacy.sql') $null | Out-Null

Write-Host '3) Control negativo: validate debe FALLAR sobre la linea base'
$script:lastLog = Join-Path $env:TEMP 'verify-schema-baseline.log'
$negative = Invoke-SchemaTest
if ($negative -eq 0) { throw 'El control negativo paso: validate NO detecta la diferencia, la verificacion no sirve.' }
Write-Host '   OK: validate falla sobre la linea base (como se esperaba)'

Write-Host '4) Scripts V2'
Write-Host '  V2_00 (prevalidacion, solo lectura)'
Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sqlDir 'V2_00__prevalidacion.sql') $null | Out-Null
Apply $core
Apply $optional
Write-Host '  V2_99 (postvalidacion)'
$post = Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sqlDir 'V2_99__postvalidacion.sql') $null | Out-String
if ($post -match 'FALTANTE') { Write-Host $post; throw 'V2_99 informa objetos FALTANTES.' }
Write-Host '   OK: V2_99 sin objetos faltantes'

Write-Host '   Control negativo: con SOLO etapa2, validate debe seguir fallando (falta etapa3)'
$script:lastLog = Join-Path $env:TEMP 'verify-schema-sin-etapa3.log'
if ((Invoke-SchemaTest) -eq 0) { throw 'Con solo etapa2 validate paso: las entidades no estan exigiendo etapa3.' }
Write-Host '   OK: validate falla sin etapa3'

Write-Host '4b) Scripts V3 (verificacion de correo)'
Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sql3Dir $stage3) $null | Out-Null
$post3 = Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sql3Dir 'V3_99__postvalidacion.sql') $null | Out-String
if ($post3 -match 'FALTANTE|ERROR') { Write-Host $post3; throw 'V3_99 informa objetos FALTANTES o usuarios sin verificar.' }
Write-Host '   OK: V3_99 sin faltantes; los usuarios existentes quedaron verificados'

Write-Host '   Control negativo: con etapa2 y etapa3 pero SIN etapa4, validate debe seguir fallando (falta birth_date)'
$script:lastLog = Join-Path $env:TEMP 'verify-schema-sin-etapa4.log'
if ((Invoke-SchemaTest) -eq 0) { throw 'Sin etapa4 validate paso: las entidades no estan exigiendo birth_date.' }
Write-Host '   OK: validate falla sin etapa4'

Write-Host '4c) Scripts V4 (fecha de nacimiento)'
# Huella de TODAS las columnas de users salvo birth_date, antes y despues: V4_01 no debe tocar nada mas.
$fingerprintQuery = "SET SESSION group_concat_max_len = 10000000; SELECT MD5(GROUP_CONCAT(CONCAT_WS('|', id, email, name, last_name, password, active+0, created_at, IFNULL(email_verified_at, 'NULL'), HEX(external_id)) ORDER BY id SEPARATOR ';')) AS huella, COUNT(*) AS usuarios FROM ${schema}.users;"
$before4 = Invoke-Mysql $itPw 'vinoteca_it' $schema $null $fingerprintQuery | Out-String
Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sql4Dir 'V4_01__birth_date.sql') $null | Out-Null
$after4 = Invoke-Mysql $itPw 'vinoteca_it' $schema $null $fingerprintQuery | Out-String
if ($before4 -ne $after4) { Write-Host $before4; Write-Host $after4; throw 'V4_01 modifico columnas de users distintas de birth_date.' }
Write-Host '   OK: el resto de las columnas de users no cambio'
$post4 = Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sql4Dir 'V4_99__postvalidacion.sql') $null | Out-String
if ($post4 -match 'FALTANTE|ERROR') { Write-Host $post4; throw 'V4_99 informa objetos FALTANTES, usuarios sin fecha o menores de edad.' }
$distinct = Invoke-Mysql $itPw 'vinoteca_it' $schema $null "SELECT COUNT(DISTINCT birth_date) AS fechas, MIN(birth_date) = DATE_SUB(CURDATE(), INTERVAL 18 YEAR) AS es_hoy_menos_18 FROM ${schema}.users;" | Out-String
if ($distinct -notmatch '\|\s+1\s+\|\s+1\s+\|') { Write-Host $distinct; throw 'Los usuarios existentes no comparten una unica fecha igual a hoy menos 18 anios.' }
Write-Host '   OK: V4_99 sin faltantes; todos los usuarios existentes quedaron con la misma fecha (hoy menos 18 anios)'

Write-Host '   Control negativo: con etapa2, etapa3 y etapa4 pero SIN etapa5, validate debe seguir fallando (falta cart_transfers)'
$script:lastLog = Join-Path $env:TEMP 'verify-schema-sin-etapa5.log'
if ((Invoke-SchemaTest) -eq 0) { throw 'Sin etapa5 validate paso: las entidades no estan exigiendo cart_transfers.' }
Write-Host '   OK: validate falla sin etapa5'

Write-Host '4d) Scripts V5 (transferencia del carrito de invitado)'
# V5_01 solo CREA una tabla: la huella de users (y el conteo de carritos) debe quedar igual.
$usersBefore5 = Invoke-Mysql $itPw 'vinoteca_it' $schema $null $fingerprintQuery | Out-String
$cartsBefore5 = Invoke-Mysql $itPw 'vinoteca_it' $schema $null "SELECT (SELECT COUNT(*) FROM ${schema}.carts) AS carritos, (SELECT COUNT(*) FROM ${schema}.cart_items) AS items;" | Out-String
Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sql5Dir 'V5_01__cart_transfers.sql') $null | Out-Null
$usersAfter5 = Invoke-Mysql $itPw 'vinoteca_it' $schema $null $fingerprintQuery | Out-String
$cartsAfter5 = Invoke-Mysql $itPw 'vinoteca_it' $schema $null "SELECT (SELECT COUNT(*) FROM ${schema}.carts) AS carritos, (SELECT COUNT(*) FROM ${schema}.cart_items) AS items;" | Out-String
if ($usersBefore5 -ne $usersAfter5 -or $cartsBefore5 -ne $cartsAfter5) { throw 'V5_01 modifico datos existentes (users, carts o cart_items).' }
Write-Host '   OK: V5_01 no modifico ningun dato existente'
$post5 = Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sql5Dir 'V5_99__postvalidacion.sql') $null | Out-String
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
        $list = Invoke-Mysql $itPw 'vinoteca_it' $schema $null "SELECT GROUP_CONCAT(CONCAT('IFNULL(CAST(', COLUMN_NAME, ' AS CHAR),''NULL'')') ORDER BY ORDINAL_POSITION SEPARATOR ',') FROM information_schema.COLUMNS WHERE TABLE_SCHEMA='$schema' AND TABLE_NAME='$t' AND COLUMN_NAME NOT IN ($newColumns);"
        $cols[$t] = (($list | Out-String) -split "`n" | Where-Object { $_ -match '^\|\s*IFNULL' } | Select-Object -First 1).Trim(' ', '|', "`r")
    }
    return (Invoke-Mysql $itPw 'vinoteca_it' $schema $null "USE $schema; SET SESSION group_concat_max_len = 100000000; SELECT (SELECT MD5(GROUP_CONCAT(CONCAT_WS('|', $($cols['orders'])) ORDER BY id SEPARATOR ';')) FROM orders) AS huella_orders, (SELECT MD5(GROUP_CONCAT(CONCAT_WS('|', $($cols['order_items'])) ORDER BY id SEPARATOR ';')) FROM order_items) AS huella_order_items, (SELECT COUNT(*) FROM orders) AS pedidos, (SELECT COUNT(*) FROM order_items) AS items;") | Out-String
}
$ordersBefore6 = Get-OrdersFingerprint
Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sql6Dir 'V6_01__order_price_history.sql') $null | Out-Null
$ordersAfter6 = Get-OrdersFingerprint
if ($ordersBefore6 -ne $ordersAfter6) { Write-Host $ordersBefore6; Write-Host $ordersAfter6; throw 'V6_01 modifico datos de orders u order_items.' }
Write-Host '   OK: V6_01 no modifico ninguna fila de orders ni de order_items'
$post6 = Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sql6Dir 'V6_99__postvalidacion.sql') $null | Out-String
if ($post6 -match 'FALTANTE|ERROR') { Write-Host $post6; throw 'V6_99 informa objetos FALTANTES o datos incoherentes.' }
Write-Host '   OK: V6_99 sin faltantes ni incoherencias (columnas, CHECK y coherencia de importes)'
$legacy6 = Invoke-Mysql $itPw 'vinoteca_it' $schema $null "USE $schema; SELECT (SELECT COUNT(*) FROM order_items) AS items, (SELECT COUNT(*) FROM order_items WHERE original_unit_price IS NULL AND discount_amount IS NULL AND price_source IS NULL AND promotion_id IS NULL AND promotion_name_snapshot IS NULL AND promotion_detail_snapshot IS NULL) AS items_todo_null, (SELECT COUNT(*) FROM orders) AS pedidos, (SELECT COUNT(*) FROM orders WHERE items_original_total IS NULL AND promotions_discount_total IS NULL) AS pedidos_todo_null;" | Out-String
if ($legacy6 -notmatch '\|\s+(\d+)\s+\|\s+\1\s+\|\s+(\d+)\s+\|\s+\2\s+\|') { Write-Host $legacy6; throw 'Los pedidos historicos no quedaron con las columnas nuevas en NULL.' }
Write-Host '   OK: todos los pedidos e items historicos quedaron con las columnas nuevas en NULL'

# CHECK: cada prueba corre en una transaccion que no se confirma. Se toma un item existente como base.
if (((Invoke-Mysql $itPw 'vinoteca_it' $schema $null "USE $schema; SELECT COUNT(*) AS items FROM order_items;") | Out-String) -match '\|\s+0\s+\|') {
    throw 'La linea base no tiene items de pedido para probar los CHECK.'
}
function Test-Check([string]$name, [string]$sql, [bool]$mustBeRejected) {
    $rejected = $false
    try {
        Invoke-Mysql $itPw 'vinoteca_it' $schema $null "USE $schema; START TRANSACTION; $sql ROLLBACK;" | Out-Null
    } catch {
        if ("$_" -match '3819|Check constraint|1062|Duplicate entry|1452|foreign key constraint fails') { $rejected = $true } else { throw }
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

Write-Host '   Control negativo: con etapa2 a etapa6 pero SIN etapa7, validate debe seguir fallando (faltan campaigns, promotions y promotion_variants)'
$script:lastLog = Join-Path $env:TEMP 'verify-schema-sin-etapa7.log'
if ((Invoke-SchemaTest) -eq 0) { throw 'Sin etapa7 validate paso: las entidades no estan exigiendo campaigns y promotions.' }
Write-Host '   OK: validate falla sin etapa7'

Write-Host '4f) Scripts V7 (campanas y promociones)'
$permitEnumBefore7 = Invoke-Mysql $itPw 'vinoteca_it' $schema $null "SELECT COLUMN_TYPE FROM information_schema.COLUMNS WHERE TABLE_SCHEMA='$schema' AND TABLE_NAME='permit_entity' AND COLUMN_NAME='permit';" | Out-String
# La base de desarrollo tiene una columna heredada role_permits.permits_id (NOT NULL, sin valor por defecto) que la linea base
# no trae: se la agrega aca para ensayar la V7 en las mismas condiciones.
Invoke-Mysql $itPw 'vinoteca_it' $schema $null "USE $schema; ALTER TABLE role_permits ADD COLUMN permits_id BIGINT NOT NULL;" | Out-Null
$pre7 = Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sql7Dir 'V7_00__prevalidacion.sql') $null | Out-String
if ($pre7 -notmatch 'BLOQUEA el alta de permisos') { Write-Host $pre7; throw 'V7_00 no detecto la columna heredada role_permits.permits_id sin valor por defecto.' }
if ($pre7 -match 'BLOQUEO') { Write-Host $pre7; throw 'V7_00 informa BLOQUEO sobre la linea base migrada.' }
Write-Host '   OK: V7_00 sin bloqueos'
$ordersBefore7 = Get-OrdersFingerprint
Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sql7Dir 'V7_01__campaigns_promotions.sql') $null | Out-Null
$ordersAfter7 = Get-OrdersFingerprint
if ($ordersBefore7 -ne $ordersAfter7) { Write-Host $ordersBefore7; Write-Host $ordersAfter7; throw 'V7_01 modifico datos de orders u order_items.' }
Write-Host '   OK: V7_01 no modifico ninguna fila de orders ni de order_items'
$post7 = Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sql7Dir 'V7_99__postvalidacion.sql') $null | Out-String
if ($post7 -match 'FALTANTE|ERROR') { Write-Host $post7; throw 'V7_99 informa objetos FALTANTES o datos incoherentes.' }
Write-Host '   OK: V7_99 sin faltantes (tablas, columnas, CHECK, claves y ENUM de permisos)'
# Idempotencia del paso del ENUM: reejecutar solo ese tramo no debe fallar ni duplicar valores.
$enumRerun = (Get-Content (Join-Path $sql7Dir 'V7_01__campaigns_promotions.sql') -Raw)
$enumRerun = $enumRerun.Substring($enumRerun.IndexOf('SET @permit_enum'))
$enumRerunFile = Join-Path $env:TEMP 'V7_01_solo_enum.sql'
Set-Content -Path $enumRerunFile -Value $enumRerun -Encoding utf8
Invoke-Mysql $itPw 'vinoteca_it' $schema $enumRerunFile $null | Out-Null
Write-Host '   OK: el paso del ENUM de permisos es reejecutable'

# CHECK de las tablas nuevas y FK de order_items (cada prueba en una transaccion que no se confirma).
function New-Campaign7([string]$extra) { "INSERT INTO campaigns (external_id, name, slug, start_at, end_at, active, created_at, updated_at$($extra.Split('|')[0])) VALUES (UNHEX(REPLACE(UUID(),'-','')), 'C', CONCAT('c-', UUID()), '2026-01-01 00:00:00', '2026-02-01 00:00:00', 0, NOW(), NOW()$($extra.Split('|')[1]));" }
function New-Promo7([string]$type, [string]$value, [string]$buy, [string]$pay, [string]$start = "'2026-01-01 00:00:00'", [string]$end = "'2026-02-01 00:00:00'") {
    "INSERT INTO promotions (external_id, name, type, discount_value, buy_qty, pay_qty, start_at, end_at, active, created_at, updated_at) VALUES (UNHEX(REPLACE(UUID(),'-','')), 'P', '$type', $value, $buy, $pay, $start, $end, 0, NOW(), NOW());"
}
Test-Check 'promocion PERCENT_OFF 15%' (New-Promo7 'PERCENT_OFF' 15 NULL NULL) $false
Test-Check 'promocion AMOUNT_OFF 500' (New-Promo7 'AMOUNT_OFF' 500 NULL NULL) $false
Test-Check 'promocion FIXED_PRICE sin valor general' (New-Promo7 'FIXED_PRICE' NULL NULL NULL) $false
Test-Check 'promocion 2x1' (New-Promo7 'BUY_X_PAY_Y' NULL 2 1) $false
Test-Check 'promocion 3x2' (New-Promo7 'BUY_X_PAY_Y' NULL 3 2) $false
Test-Check 'PERCENT_OFF 101%' (New-Promo7 'PERCENT_OFF' 101 NULL NULL) $true
Test-Check 'PERCENT_OFF 0%' (New-Promo7 'PERCENT_OFF' 0 NULL NULL) $true
Test-Check 'PERCENT_OFF sin valor' (New-Promo7 'PERCENT_OFF' NULL NULL NULL) $true
Test-Check 'AMOUNT_OFF negativo' (New-Promo7 'AMOUNT_OFF' -5 NULL NULL) $true
Test-Check 'FIXED_PRICE con porcentaje' (New-Promo7 'FIXED_PRICE' 10 NULL NULL) $true
Test-Check 'BUY_X_PAY_Y 2x2 (no regala nada)' (New-Promo7 'BUY_X_PAY_Y' NULL 2 2) $true
Test-Check 'BUY_X_PAY_Y 3x0' (New-Promo7 'BUY_X_PAY_Y' NULL 3 0) $true
Test-Check 'BUY_X_PAY_Y sin cantidades' (New-Promo7 'BUY_X_PAY_Y' NULL NULL NULL) $true
Test-Check 'PERCENT_OFF con cantidades' (New-Promo7 'PERCENT_OFF' 10 2 1) $true
Test-Check 'tipo desconocido' (New-Promo7 'COUPON' 10 NULL NULL) $true
Test-Check 'promocion con fin igual al inicio' (New-Promo7 'PERCENT_OFF' 10 NULL NULL "'2026-01-01 00:00:00'" "'2026-01-01 00:00:00'") $true
Test-Check 'campana valida' (New-Campaign7 '|') $false
Test-Check 'campana con correo coherente' (New-Campaign7 ', last_email_sent_at, last_email_recipients|, NOW(), 3') $false
Test-Check 'campana con fecha de correo sin cantidad' (New-Campaign7 ', last_email_sent_at|, NOW()') $true
Test-Check 'campana con cantidad negativa' (New-Campaign7 ', last_email_sent_at, last_email_recipients|, NOW(), -1') $true
Test-Check 'campana con fin anterior al inicio' "INSERT INTO campaigns (external_id, name, slug, start_at, end_at, active, created_at, updated_at) VALUES (UNHEX(REPLACE(UUID(),'-','')), 'C', 'x', '2026-02-01', '2026-01-01', 0, NOW(), NOW());" $true
Test-Check 'variante con precio fijo 0' ("INSERT INTO campaigns (external_id, name, slug, start_at, end_at, active, created_at, updated_at) VALUES (UNHEX(REPLACE(UUID(),'-','')), 'C', 'x', '2026-01-01', '2026-02-01', 0, NOW(), NOW()); " + (New-Promo7 'FIXED_PRICE' NULL NULL NULL) + " INSERT INTO promotion_variants (promotion_id, product_variant_id, fixed_price) SELECT LAST_INSERT_ID(), id, 0 FROM product_variants LIMIT 1;") $true
Test-Check 'variante repetida en la misma promocion' ((New-Promo7 'FIXED_PRICE' NULL NULL NULL) + " SET @p := LAST_INSERT_ID(); INSERT INTO promotion_variants (promotion_id, product_variant_id, fixed_price) SELECT @p, id, 100 FROM product_variants LIMIT 1; INSERT INTO promotion_variants (promotion_id, product_variant_id, fixed_price) SELECT @p, id, 100 FROM product_variants LIMIT 1;") $true
function New-Scope7([string]$type, [string]$product, [string]$category, [string]$brand) {
    (New-Promo7 'PERCENT_OFF' 10 NULL NULL) + " INSERT INTO promotion_scopes (promotion_id, scope_type, product_id, category_id, brand_id) SELECT LAST_INSERT_ID(), '$type', $product, $category, $brand FROM products LIMIT 1;"
}
Test-Check 'alcance PRODUCT con producto' (New-Scope7 'PRODUCT' 'id' NULL NULL) $false
Test-Check 'alcance CATEGORY con categoria' (New-Scope7 'CATEGORY' NULL 'category_id' NULL) $false
Test-Check 'alcance BRAND con marca' (New-Scope7 'BRAND' NULL NULL 'brand_id') $false
Test-Check 'alcance PRODUCT sin producto' (New-Scope7 'PRODUCT' NULL NULL NULL) $true
Test-Check 'alcance PRODUCT con categoria en vez de producto' (New-Scope7 'PRODUCT' NULL 'category_id' NULL) $true
Test-Check 'alcance con dos destinos' (New-Scope7 'CATEGORY' 'id' 'category_id' NULL) $true
Test-Check 'alcance de tipo desconocido' (New-Scope7 'VARIANT' 'id' NULL NULL) $true
Test-Check 'alcance repetido en la misma promocion' ((New-Promo7 'PERCENT_OFF' 10 NULL NULL) + " SET @p := LAST_INSERT_ID(); INSERT INTO promotion_scopes (promotion_id, scope_type, category_id) SELECT @p, 'CATEGORY', category_id FROM products LIMIT 1; INSERT INTO promotion_scopes (promotion_id, scope_type, category_id) SELECT @p, 'CATEGORY', category_id FROM products LIMIT 1;") $true
Test-Check 'alcance con categoria inexistente' ((New-Promo7 'PERCENT_OFF' 10 NULL NULL) + " INSERT INTO promotion_scopes (promotion_id, scope_type, category_id) VALUES (LAST_INSERT_ID(), 'CATEGORY', 999999999);") $true
Test-Check 'order_items.promotion_id inexistente' "UPDATE order_items SET promotion_id = 999999999 ORDER BY id LIMIT 1;" $true
# Los permisos nuevos se pueden insertar (ENUM ampliado) y un valor desconocido sigue rechazado.
function Test-Insert([string]$name, [string]$sql, [bool]$mustFail) {
    $failed = $false
    try { Invoke-Mysql $itPw 'vinoteca_it' $schema $null "USE $schema; START TRANSACTION; $sql ROLLBACK;" | Out-Null } catch { $failed = $true }
    if ($failed -ne $mustFail) { throw "ENUM: la prueba '$name' esperaba " + $(if ($mustFail) { 'RECHAZO' } else { 'ACEPTACION' }) }
    Write-Host ("   OK: " + $(if ($mustFail) { 'rechazado ' } else { 'aceptado  ' }) + $name)
}
Test-Insert 'permiso PROMOTION_MANAGE_SCOPE' "INSERT INTO permit_entity (permit) VALUES ('PROMOTION_MANAGE_SCOPE');" $false
Test-Insert 'permiso CAMPAIGN_SEND_EMAIL' "INSERT INTO permit_entity (permit) VALUES ('CAMPAIGN_SEND_EMAIL');" $false
Test-Insert 'alta en role_permits solo con (role_id, permit_id), como hace la aplicacion (columna heredada con DEFAULT 0)' "INSERT INTO role_entity (role) VALUES ('ROLE_ADMIN'); INSERT INTO permit_entity (permit) VALUES ('CAMPAIGN_LIST'); INSERT INTO role_permits (role_id, permit_id) SELECT (SELECT id FROM role_entity LIMIT 1), id FROM permit_entity WHERE permit = 'CAMPAIGN_LIST';" $false
Test-Insert 'permiso inexistente' "INSERT INTO permit_entity (permit) VALUES ('COUPON_CREATE');" $true
# Borrar una promocion deja el item con promotion_id NULL y sin tocar importes (ON DELETE SET NULL).
$setNull = Invoke-Mysql $itPw 'vinoteca_it' $schema $null ("USE $schema; START TRANSACTION; " + (New-Promo7 'PERCENT_OFF' 10 NULL NULL) + " SET @p := LAST_INSERT_ID(); UPDATE order_items SET promotion_id = @p, original_unit_price = unit_price, discount_amount = original_unit_price * quantity - subtotal, price_source = 'PROMOTION', promotion_name_snapshot = 'P', promotion_detail_snapshot = '2x1' ORDER BY id LIMIT 1; SET @i := (SELECT id FROM order_items WHERE promotion_id = @p); DELETE FROM promotions WHERE id = @p; SELECT (SELECT promotion_id IS NULL FROM order_items WHERE id = @i) AS promo_en_null, (SELECT price_source FROM order_items WHERE id = @i) AS origen; ROLLBACK;") | Out-String
if ($setNull -notmatch '\|\s+1\s+\|\s+PROMOTION\s+\|') { Write-Host $setNull; throw 'Borrar una promocion no dejo promotion_id en NULL conservando el origen del item.' }
Write-Host '   OK: borrar una promocion deja promotion_id en NULL y conserva el desglose del item'

Write-Host '   Control negativo: con etapa2 a etapa7 pero SIN etapa8, validate debe seguir fallando (falta campaigns.send_email_on_publish)'
$script:lastLog = Join-Path $env:TEMP 'verify-schema-sin-etapa8.log'
if ((Invoke-SchemaTest) -eq 0) { throw 'Sin etapa8 validate paso: la entidad no exige send_email_on_publish.' }
Write-Host '   OK: validate falla sin etapa8'

Write-Host '4g) Scripts V8 (correo simple al publicar una campana)'
$campaignInsert = "INSERT INTO campaigns (external_id, name, slug, start_at, end_at, active, created_at, updated_at{0}) VALUES (UNHEX(REPLACE(UUID(),'-','')), '{1}', '{2}', '2026-01-01 00:00:00', '2026-12-31 00:00:00', 0, NOW(), NOW(){3});"
Invoke-Mysql $itPw 'vinoteca_it' $schema $null ("USE $schema; " + ($campaignInsert -f '', 'Campana A', 'campana-a', '')) | Out-Null
Invoke-Mysql $itPw 'vinoteca_it' $schema $null ("USE $schema; " + ($campaignInsert -f ', last_email_sent_at, last_email_recipients', 'Campana B', 'campana-b', ", '2026-02-01 10:00:00', 7")) | Out-Null

# V8_00 y V8_01 se detienen si hay un envio de correo registrado (datos que se perderian).
$pre8Blocked = Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sql8Dir 'V8_00__prevalidacion.sql') $null | Out-String
if ($pre8Blocked -notmatch 'BLOQUEO: hay datos que se perderian') { Write-Host $pre8Blocked; throw 'V8_00 no detecto la campana con un envio registrado.' }
$guardStopped = $false
try { Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sql8Dir 'V8_01__campaign_email_on_publish.sql') $null | Out-Null } catch { $guardStopped = $true }
if (-not $guardStopped) { throw 'V8_01 se aplico aunque habia un envio registrado: la guarda no funciona.' }
$stillThere = Invoke-Mysql $itPw 'vinoteca_it' $schema $null "SELECT COUNT(*) AS columnas FROM information_schema.COLUMNS WHERE TABLE_SCHEMA='$schema' AND TABLE_NAME='campaigns' AND COLUMN_NAME IN ('last_email_sent_at','last_email_recipients','send_email_on_publish');" | Out-String
if ($stillThere -notmatch '\|\s+2\s+\|') { Write-Host $stillThere; throw 'La guarda de V8_01 dejo la tabla a medio modificar.' }
Write-Host '   OK: V8_00 avisa BLOQUEO y V8_01 se detiene sin tocar nada si hay un envio registrado'
Invoke-Mysql $itPw 'vinoteca_it' $schema $null "USE $schema; DELETE FROM campaigns WHERE slug = 'campana-b';" | Out-Null

$pre8 = Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sql8Dir 'V8_00__prevalidacion.sql') $null | Out-String
if ($pre8 -match 'BLOQUEO') { Write-Host $pre8; throw 'V8_00 informa BLOQUEO sobre la base migrada hasta V7 (sin envios registrados).' }
Write-Host '   OK: V8_00 sin bloqueos'
function Get-V8Fingerprint {
    $text = Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sql8Dir 'V8_00__prevalidacion.sql') $null | Out-String
    $i = $text.IndexOf('2. conteo exacto')
    return ($text.Substring($i) -split "`r?`n" | Where-Object { $_.Trim() }) -join "`n"
}
$fingerprintBefore8 = Get-V8Fingerprint
Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sql8Dir 'V8_01__campaign_email_on_publish.sql') $null | Out-Null
if ((Get-V8Fingerprint) -ne $fingerprintBefore8) { throw 'V8_01 modifico datos o estructura fuera de lo previsto (huellas distintas).' }
Write-Host '   OK: V8_01 no modifico ninguna fila ni nada fuera de campaigns (huellas identicas)'
$post8 = Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sql8Dir 'V8_99__postvalidacion.sql') $null | Out-String
if ($post8 -match 'FALTANTE|ERROR') { Write-Host $post8; throw 'V8_99 informa objetos FALTANTES o datos incoherentes.' }
Write-Host '   OK: V8_99 sin faltantes'
$kept = Invoke-Mysql $itPw 'vinoteca_it' $schema $null "USE $schema; SELECT name, send_email_on_publish + 0 AS casilla FROM campaigns WHERE slug = 'campana-a';" | Out-String
if ($kept -notmatch 'Campana A\s+\|\s+0') { Write-Host $kept; throw 'La campana existente no conservo sus datos o quedo con la casilla marcada.' }
Write-Host '   OK: la campana existente se conservo y quedo con la casilla desmarcada'
Test-Insert 'campana nueva con la casilla marcada' ($campaignInsert -f ', send_email_on_publish', 'Campana C', 'campana-c', ', 1') $false
Test-Insert 'campana nueva sin indicar la casilla (queda desmarcada por defecto)' ($campaignInsert -f '', 'Campana D', 'campana-d', '') $false
$defaultFlag = Invoke-Mysql $itPw 'vinoteca_it' $schema $null "USE $schema; START TRANSACTION; $($campaignInsert -f '', 'Campana E', 'campana-e', '') SELECT send_email_on_publish + 0 AS casilla FROM campaigns WHERE slug = 'campana-e'; ROLLBACK;" | Out-String
if ($defaultFlag -notmatch '\|\s+0\s+\|') { Write-Host $defaultFlag; throw 'La casilla no queda desmarcada por defecto.' }
Write-Host '   OK: la casilla queda desmarcada por defecto'

Write-Host '   Control negativo: SIN etapa9 validate debe fallar (faltan las columnas de Cloudinary y la tabla de pendientes)'
$script:lastLog = Join-Path $env:TEMP 'verify-schema-sin-etapa9.log'
if ((Invoke-SchemaTest) -eq 0) { throw 'Sin etapa9 validate paso: las entidades no estan exigiendo las columnas de Cloudinary.' }
Write-Host '   OK: validate falla sin etapa9'

Write-Host '4h) Scripts V9 (imagenes en Cloudinary)'
function Apply-V9 {
    $pre9 = Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sql9Dir 'V9_00__prevalidacion.sql') $null | Out-String
    if ($pre9 -match 'BLOQUEO') { Write-Host $pre9; throw 'V9_00 informa BLOQUEO.' }
    foreach ($step in @(@('V9_01__cloudinary_columns.sql', 'V9_01_99__postvalidacion_columnas.sql'),
                        @('V9_02__cloudinary_pending_deletions.sql', 'V9_02_99__postvalidacion_pendientes.sql'))) {
        Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sql9Dir $step[0]) $null | Out-Null
        $post9 = Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sql9Dir $step[1]) $null | Out-String
        if ($post9 -match 'FALTANTE|\|\s+ERROR') { Write-Host $post9; throw "$($step[1]) informa problemas." }
    }
}
Apply-V9
Write-Host '   OK: V9_01 y V9_02 aplicadas con sus postvalidaciones'

Write-Host '   Control negativo: SIN etapa10 validate debe fallar (faltan las columnas de ubicacion)'
$script:lastLog = Join-Path $env:TEMP 'verify-schema-sin-etapa10.log'
if ((Invoke-SchemaTest) -eq 0) { throw 'Sin etapa10 validate paso: las entidades no estan exigiendo las columnas de ubicacion.' }
Write-Host '   OK: validate falla sin etapa10'

Write-Host '4i) Scripts V10 (ubicacion de direcciones)'
function Invoke-V10([string]$file) { Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sql10Dir $file) $null | Out-String }
# Conteos de todas las tablas y huellas de addresses y orders sin las columnas de la V10.
function Get-V10Fingerprint {
    $text = Invoke-V10 'V10_00__prevalidacion.sql'
    return ($text.Substring($text.IndexOf('3. conteo exacto')) -split "`r?`n" | Where-Object { $_.Trim() }) -join "`n"
}
function Apply-V10 {
    $pre10 = Invoke-V10 'V10_00__prevalidacion.sql'
    if ($pre10 -match 'BLOQUEO') { Write-Host $pre10; throw 'V10_00 informa BLOQUEO.' }
    $before = Get-V10Fingerprint
    Invoke-V10 'V10_01__address_location.sql' | Out-Null
    Invoke-V10 'V10_02__order_delivery_location.sql' | Out-Null
    $post10 = Invoke-V10 'V10_99__postvalidacion.sql'
    if ($post10 -match 'FALTANTE|\|\s+ERROR') { Write-Host $post10; throw 'V10_99 informa problemas.' }
    if ((Get-V10Fingerprint) -ne $before) { throw 'La V10 modifico datos existentes (conteos o huellas distintos).' }
}
Apply-V10
Write-Host '   OK: V10_01 y V10_02 aplicadas, postvalidadas y sin cambios en los datos previos'

function Test-V10([string]$name, [string]$update, [bool]$mustBeRejected) {
    $rejected = $false
    try { Invoke-Mysql $itPw 'vinoteca_it' $schema $null "USE $schema; START TRANSACTION; $update ORDER BY id LIMIT 1; ROLLBACK;" | Out-Null }
    catch { if ("$_" -notmatch 'Check constraint|Data too long') { throw }; $rejected = $true }
    if ($rejected -ne $mustBeRejected) { throw "V10: resultado inesperado para '$name' (rechazado=$rejected)." }
    Write-Host ("   OK: {0}  {1}" -f $(if ($mustBeRejected) { 'rechazado' } else { 'aceptado ' }), $name)
}
$rows = Invoke-Mysql $itPw 'vinoteca_it' $schema $null "SELECT (SELECT COUNT(*) > 0 FROM $schema.addresses) AS d, (SELECT COUNT(*) > 0 FROM $schema.orders) AS p;" | Out-String
if ($rows -notmatch '\|\s+1\s+\|\s+1\s+\|') { Write-Host $rows; throw 'V10: el esquema de prueba no tiene direcciones y pedidos para probar los CHECK.' }
Test-V10 'punto completo' "UPDATE addresses SET latitude = -38.0055, longitude = -57.5426, location_confirmed_at = NOW(6)" $false
Test-V10 'solo provincia y pais' "UPDATE addresses SET province = 'Buenos Aires', country_code = 'AR'" $false
Test-V10 'latitud sin longitud' "UPDATE addresses SET latitude = -38, location_confirmed_at = NOW(6)" $true
Test-V10 'punto sin fecha' "UPDATE addresses SET latitude = -38, longitude = -57" $true
Test-V10 'latitud fuera de rango' "UPDATE addresses SET latitude = 91, longitude = 0, location_confirmed_at = NOW(6)" $true
Test-V10 'longitud fuera de rango' "UPDATE addresses SET latitude = 0, longitude = -181, location_confirmed_at = NOW(6)" $true
Test-V10 'pais en minusculas' "UPDATE addresses SET country_code = 'ar'" $true
Test-V10 'pais de tres letras' "UPDATE addresses SET country_code = 'ARG'" $true
Test-V10 'punto en un pedido' "UPDATE orders SET delivery_latitude = -38, delivery_longitude = -57" $false
Test-V10 'pedido con latitud sola' "UPDATE orders SET delivery_latitude = -38" $true

Write-Host '   Control negativo: SIN etapa11 validate debe fallar (faltan las columnas de costos)'
$script:lastLog = Join-Path $env:TEMP 'verify-schema-sin-etapa11.log'
if ((Invoke-SchemaTest) -eq 0) { throw 'Sin etapa11 validate paso: las entidades no estan exigiendo los costos.' }
Write-Host '   OK: validate falla sin etapa11'

Write-Host '4j) Scripts V11 (costos)'
function Invoke-V11([string]$file) { Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sql11Dir $file) $null | Out-String }
# Conteos de todas las tablas y huellas de variantes, movimientos y lineas sin las columnas de la V11.
function Get-V11Fingerprint {
    $text = Invoke-V11 'V11_00__prevalidacion.sql'
    return $text.Substring($text.IndexOf('3. conteo exacto'))
}
function Apply-V11 {
    $pre11 = Invoke-V11 'V11_00__prevalidacion.sql'
    if ($pre11 -match 'BLOQUEO') { Write-Host $pre11; throw 'V11_00 informa BLOQUEO.' }
    $before = Get-V11Fingerprint
    foreach ($f in 'V11_01__variant_costs.sql', 'V11_02__movement_costs.sql', 'V11_03__order_item_costs.sql', 'V11_04__cost_permit.sql', 'V11_05__estimated_initial_costs.sql') {
        Invoke-V11 $f | Out-Null
    }
    $post11 = Invoke-V11 'V11_99__postvalidacion.sql'
    if ($post11 -match 'FALTANTE|\|\s+ERROR') { Write-Host $post11; throw 'V11_99 informa problemas.' }
    if ((Get-V11Fingerprint) -ne $before) { throw 'La V11 modifico datos existentes (conteos o huellas distintos).' }
}
Apply-V11
Write-Host '   OK: V11 aplicada, postvalidada y sin cambios en los datos previos (incluido el stock)'

function Test-V11([string]$name, [string]$update, [bool]$mustBeRejected) {
    $rejected = $false
    try { Invoke-Mysql $itPw 'vinoteca_it' $schema $null "USE $schema; START TRANSACTION; $update; ROLLBACK;" | Out-Null }
    catch { $rejected = $true }
    if ($rejected -ne $mustBeRejected) { throw "V11: resultado inesperado para '$name' (rechazado=$rejected)." }
}
# 65 % automatico: todas las variantes previas, con ese valor y origen; repetirlo no sobrescribe ni aunque cambie el precio.
function Get-V11Costs { Invoke-Mysql $itPw 'vinoteca_it' $schema $null "USE $schema; SELECT COUNT(*) AS total, SUM(average_cost = ROUND(price * 0.65, 2) AND initial_cost = average_cost AND cost_source = 'ESTIMATED_INITIAL_COST') AS estimadas, SUM(average_cost) AS suma FROM product_variants" | Out-String }
$estimated = Get-V11Costs
if ($estimated -notmatch '\|\s+([1-9]\d*)\s+\|\s+\1\s+\|') { Write-Host $estimated; throw 'V11_05 no dejo todas las variantes previas con el 65 %.' }
Invoke-Mysql $itPw 'vinoteca_it' $schema $null "USE $schema; UPDATE product_variants SET price = price * 2" | Out-Null
$sum = ((Get-V11Costs) -split '\|')[-2]
Invoke-V11 'V11_05__estimated_initial_costs.sql' | Out-Null
if (((Get-V11Costs) -split '\|')[-2] -ne $sum) { throw 'V11_05 sobrescribio costos al repetirse.' }
Invoke-Mysql $itPw 'vinoteca_it' $schema $null "USE $schema; UPDATE product_variants SET price = price / 2" | Out-Null
Write-Host '   OK: V11_05 estima el 65 % solo una vez'
Test-V11 'inicial estimado' "UPDATE product_variants SET initial_cost = 5, initial_cost_source = 'ESTIMATED_INITIAL_COST'" $false
Test-V11 'inicial sin origen' "UPDATE product_variants SET initial_cost = 5, initial_cost_source = NULL" $true
Test-V11 'inicial de compra' "UPDATE product_variants SET initial_cost = 5, initial_cost_source = 'PURCHASE'" $true
Test-V11 'costo con origen' "UPDATE product_variants SET average_cost = 100, cost_source = 'ESTIMATED_INITIAL_COST'" $false
Test-V11 'costo cero' "UPDATE product_variants SET average_cost = 0, cost_source = 'PURCHASE'" $false
Test-V11 'costo negativo' "UPDATE product_variants SET average_cost = -1, cost_source = 'PURCHASE'" $true
Test-V11 'costo sin origen' "UPDATE product_variants SET average_cost = 1, cost_source = NULL" $true
Test-V11 'origen desconocido' "UPDATE product_variants SET average_cost = 1, cost_source = 'OTRO'" $true
Test-V11 'recepcion sin costo' "UPDATE stock_movements SET received_on = CURDATE()" $true
Test-V11 'proveedor inexistente' "UPDATE stock_movements SET supplier_id = 999999" $true
Test-V11 'linea con costo y origen' "UPDATE order_items SET unit_cost = 5, unit_cost_source = 'MIXED'" $false
Test-V11 'linea con costo sin origen' "UPDATE order_items SET unit_cost = 5" $true
Write-Host '   OK: los CHECK y la clave foranea de la V11 se hacen cumplir'

Write-Host '   Control negativo: SIN etapa12 validate debe fallar (faltan snapshots, aprobacion y tablas nuevas)'
$script:lastLog = Join-Path $env:TEMP 'verify-schema-sin-etapa12.log'
if ((Invoke-SchemaTest) -eq 0) { throw 'Sin etapa12 validate paso: las entidades no estan exigiendo la V12.' }
Write-Host '   OK: validate falla sin etapa12'

Write-Host '4k) Scripts V12 (datos historicos, inventario y permisos)'
function Invoke-V12([string]$file) { Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sql12Dir $file) $null | Out-String }
function Get-V12Fingerprint {
    $text = Invoke-V12 'V12_00__prevalidacion.sql'
    return $text.Substring($text.IndexOf('3. conteo exacto'))
}
function Apply-V12 {
    $pre12 = Invoke-V12 'V12_00__prevalidacion.sql'
    if ($pre12 -match 'BLOQUEO') { Write-Host $pre12; throw 'V12_00 informa BLOQUEO.' }
    $before = Get-V12Fingerprint
    foreach ($f in 'V12_01__payment_approval.sql', 'V12_02__sales_snapshots.sql', 'V12_03__creation_dates.sql', 'V12_04__stock_settings.sql', 'V12_05__inventory_snapshots.sql', 'V12_06__stats_permit.sql', 'V12_07__historical_data.sql', 'V12_07__historical_data.sql') {
        Invoke-V12 $f | Out-Null
    }
    $post12 = Invoke-V12 'V12_99__postvalidacion.sql'
    if ($post12 -match 'FALTANTE|\|\s+ERROR') { Write-Host $post12; throw 'V12_99 informa problemas.' }
    if ((Get-V12Fingerprint) -ne $before) { throw 'La V12 modifico datos existentes (conteos o huellas distintos).' }
}
Invoke-Mysql $itPw 'vinoteca_it' $schema $null "USE $schema; INSERT IGNORE INTO payments (amount, created_at, external_id, payment_method, status, order_id) SELECT 10, '2020-01-02 03:04:05', UUID_TO_BIN(UUID()), 'CASH', 'APPROVED', id FROM orders ORDER BY id LIMIT 1;" | Out-Null
Apply-V12
$recovered = Invoke-Mysql $itPw 'vinoteca_it' $schema $null "USE $schema; SELECT COUNT(*) AS aprobados, SUM(approved_at = created_at AND approved_at_source = 'RECOVERED_FROM_CREATED_AT') AS recuperados FROM payments WHERE status = 'APPROVED';" | Out-String
if ($recovered -notmatch '\|\s+([1-9]\d*)\s+\|\s+\1\s+\|') { Write-Host $recovered; throw 'V12_07 no recupero la fecha de los pagos aprobados.' }
Write-Host '   OK: V12 aplicada, postvalidada, repetible la carga y sin cambios en los datos previos'

function Test-V12([string]$name, [string]$sql, [bool]$mustBeRejected) {
    $rejected = $false
    try { Invoke-Mysql $itPw 'vinoteca_it' $schema $null "USE $schema; START TRANSACTION; $sql; ROLLBACK;" | Out-Null }
    catch { $rejected = $true }
    if ($rejected -ne $mustBeRejected) { throw "V12: resultado inesperado para '$name' (rechazado=$rejected)." }
}
$run = "INSERT INTO inventory_snapshot_runs (snapshot_date, status, started_at, finished_at, variants_captured) VALUES ('2030-01-01', "
$snap = "INSERT INTO inventory_snapshots (snapshot_date, variant_id, captured_at, stock, sale_price, sale_value, variant_active) SELECT '2030-01-01', id, NOW(6), 1, 1, 1, 1 FROM product_variants ORDER BY id LIMIT 1"
Test-V12 'fecha sin origen' "UPDATE payments SET approved_at_source = NULL WHERE approved_at IS NOT NULL" $true
Test-V12 'origen desconocido' "UPDATE payments SET approved_at = NOW(6), approved_at_source = 'OTRO'" $true
Test-V12 'segunda configuracion' "INSERT INTO stock_settings (id, low_stock_threshold) VALUES (2, 5)" $true
Test-V12 'minimo negativo' "UPDATE stock_settings SET low_stock_threshold = -1" $true
Test-V12 'una captura' $snap $false
Test-V12 'captura duplicada' "$snap; $snap" $true
Test-V12 'dos fallos el mismo dia' "$run 'FAILED', NOW(6), NOW(6), 0); $run 'FAILED', NOW(6), NOW(6), 0)" $false
Test-V12 'dos exitos el mismo dia' "$run 'SUCCESS', NOW(6), NOW(6), 0); $run 'SUCCESS', NOW(6), NOW(6), 0)" $true
Test-V12 'estado desconocido' "$run 'OTRO', NOW(6), NOW(6), 0)" $true
Test-V12 'categoria inexistente' "UPDATE order_items SET category_id_snapshot = 999999" $true
Write-Host '   OK: las restricciones de la V12 se hacen cumplir'

Write-Host '5) ddl-auto=validate con las entidades actuales'
$script:lastLog = Join-Path $env:TEMP 'verify-schema-migrated.log'
if ((Invoke-SchemaTest) -ne 0) { throw "validate FALLA con el esquema migrado. Ver $script:lastLog" }
Write-Host '   OK: las entidades actuales son compatibles con el esquema migrado'

if (-not $SkipRollback) {
    Write-Host '6) Rollback V8_90, V7_90, V6_90, V5_90, V4_90, V3_90 y V2_90, y reaplicacion'
    # El paso 5 arranca la aplicacion (el inicializador de seguridad carga roles y permisos): se compara contra el estado
    # justo antes de revertir, y el efecto de V8_01 ya se comparo en el paso 4g.
    # La V10 se revierte primero (las huellas de las etapas anteriores incluyen todas las columnas de orders).
    # La V12 se revierte primero: las huellas de la V11 incluyen todas las columnas de las tablas.
    $before12 = Get-V12Fingerprint
    Invoke-Mysql $itPw 'vinoteca_it' $schema $null "USE $schema; UPDATE stock_settings SET low_stock_threshold = 3;" | Out-Null
    $guard12 = $false
    try { Invoke-V12 'V12_90__rollback.sql' | Out-Null } catch { if ("$_" -notmatch 'v12_detenido') { throw }; $guard12 = $true }
    if (-not $guard12) { throw 'V12_90 elimino la V12 aunque habia datos nuevos.' }
    # El paso 5 arranca la aplicacion: no deja capturas (desactivadas) y el stock minimo vuelve al inicial.
    Invoke-Mysql $itPw 'vinoteca_it' $schema $null "USE $schema; UPDATE stock_settings SET low_stock_threshold = 10, updated_at = NULL;" | Out-Null
    Invoke-V12 'V12_90__rollback.sql' | Out-Null
    $sinPermisos12 = { param($text) ($text -split "`n" | Where-Object { $_ -notmatch '\|\s+(permit_entity|role_permits)\s+\|' }) -join "`n" }
    if ((& $sinPermisos12 (Get-V12Fingerprint)) -ne (& $sinPermisos12 $before12)) { throw 'Tras V12_90 los datos previos no coinciden.' }
    Write-Host '   OK: V12_90 se detiene si hay datos nuevos; sin ellos revierte sin tocar los datos previos'
    $before11 = Get-V11Fingerprint
    Invoke-Mysql $itPw 'vinoteca_it' $schema $null "USE $schema; UPDATE product_variants SET average_cost = 1, cost_source = 'PURCHASE' LIMIT 1;" | Out-Null
    $guard11 = $false
    try { Invoke-V11 'V11_90__rollback.sql' | Out-Null } catch { if ("$_" -notmatch 'v11_detenido') { throw }; $guard11 = $true }
    if (-not $guard11) { throw 'V11_90 elimino las columnas aunque habia costos.' }
    Invoke-Mysql $itPw 'vinoteca_it' $schema $null "USE $schema; UPDATE product_variants SET average_cost = ROUND(price * 0.65, 2), cost_source = 'ESTIMATED_INITIAL_COST';" | Out-Null
    Invoke-V11 'V11_90__rollback.sql' | Out-Null
    # La aplicacion inserta los permisos nuevos al arrancar y la reversa los borra: esas dos tablas se comparan sin conteo.
    $sinPermisos = { param($text) ($text -split "`n" | Where-Object { $_ -notmatch '\|\s+(permit_entity|role_permits)\s+\|' }) -join "`n" }
    if ((& $sinPermisos (Get-V11Fingerprint)) -ne (& $sinPermisos $before11)) { throw 'Tras V11_90 los datos previos no coinciden.' }
    Write-Host '   OK: V11_90 se detiene si hay costos reales; con solo la estimacion quita las columnas sin tocar los datos previos'
    $before10 = Get-V10Fingerprint
    Invoke-Mysql $itPw 'vinoteca_it' $schema $null "USE $schema; UPDATE addresses SET province = 'Prueba' ORDER BY id LIMIT 1;" | Out-Null
    $guard10 = $false
    try { Invoke-V10 'V10_90__rollback.sql' | Out-Null } catch { if ("$_" -notmatch 'v10_detenido') { throw }; $guard10 = $true }
    if (-not $guard10) { throw 'V10_90 elimino las columnas aunque habia datos nuevos.' }
    Invoke-Mysql $itPw 'vinoteca_it' $schema $null "USE $schema; UPDATE addresses SET province = NULL;" | Out-Null
    Invoke-V10 'V10_90__rollback.sql' | Out-Null
    if ((Get-V10Fingerprint) -ne $before10) { throw 'Tras V10_90 los datos previos no coinciden.' }
    $left10 = Invoke-Mysql $itPw 'vinoteca_it' $schema $null "SELECT COUNT(*) AS columnas FROM information_schema.COLUMNS WHERE TABLE_SCHEMA='$schema' AND COLUMN_NAME IN ('latitude','longitude','location_confirmed_at','country_code','province','delivery_latitude','delivery_longitude','delivery_country_code','delivery_province');" | Out-String
    if ($left10 -notmatch '\|\s+0\s+\|') { Write-Host $left10; throw 'V10_90 dejo columnas de la V10.' }
    Write-Host '   OK: V10_90 se detiene si hay ubicaciones; sin ellas quita las columnas sin tocar los datos previos'
    # Las reversas V9_*_90 vienen comentadas a proposito; en este esquema descartable se revierte la V9 aca.
    Invoke-Mysql $itPw 'vinoteca_it' $schema $null "USE $schema; DROP TABLE cloudinary_pending_deletions; ALTER TABLE product_images DROP INDEX uk_product_images_public_id, DROP COLUMN secure_url, DROP COLUMN public_id; ALTER TABLE campaigns DROP INDEX uk_campaigns_cover_public_id, DROP COLUMN cover_secure_url, DROP COLUMN cover_public_id;" | Out-Null
    $fingerprintBeforeRollback8 = Get-V8Fingerprint
    Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sql8Dir 'V8_90__rollback.sql') $null | Out-Null
    if ((Get-V8Fingerprint) -ne $fingerprintBeforeRollback8) { throw 'Tras V8_90 los datos o la estructura no coinciden con los previos al rollback.' }
    $restored = Invoke-Mysql $itPw 'vinoteca_it' $schema $null "SELECT COUNT(*) AS columnas FROM information_schema.COLUMNS WHERE TABLE_SCHEMA='$schema' AND TABLE_NAME='campaigns' AND COLUMN_NAME IN ('last_email_sent_at','last_email_recipients') ; SELECT COUNT(*) AS casilla FROM information_schema.COLUMNS WHERE TABLE_SCHEMA='$schema' AND TABLE_NAME='campaigns' AND COLUMN_NAME = 'send_email_on_publish';" | Out-String
    if ($restored -notmatch '\|\s+2\s+\|[\s\S]*\|\s+0\s+\|') { Write-Host $restored; throw 'V8_90 no restauro las columnas del correo manual y quito la casilla.' }
    Write-Host '   OK: V8_90 devolvio campaigns a su estado previo (huellas identicas, la campana existente intacta)'
    # Se cargan los permisos nuevos y una campana con promocion para comprobar que el rollback los elimina.
    Invoke-Mysql $itPw 'vinoteca_it' $schema $null "USE $schema; INSERT IGNORE INTO role_entity (id, role) VALUES (1, 'ROLE_ADMIN'); INSERT IGNORE INTO permit_entity (permit) VALUES ('CAMPAIGN_CREATE'), ('PROMOTION_MANAGE_SCOPE'); INSERT IGNORE INTO role_permits (permit_id, role_id) SELECT p.id, r.id FROM permit_entity p, (SELECT id FROM role_entity LIMIT 1) r WHERE p.permit IN ('CAMPAIGN_CREATE','PROMOTION_MANAGE_SCOPE');" | Out-Null
    Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sql7Dir 'V7_90__rollback.sql') $null | Out-Null
    $ordersAfterRollback7 = Get-OrdersFingerprint
    if ($ordersBefore7 -ne $ordersAfterRollback7) { throw 'Tras V7_90 los datos de orders u order_items no coinciden con los previos a V7_01.' }
    $permitEnumAfter7 = Invoke-Mysql $itPw 'vinoteca_it' $schema $null "SELECT COLUMN_TYPE FROM information_schema.COLUMNS WHERE TABLE_SCHEMA='$schema' AND TABLE_NAME='permit_entity' AND COLUMN_NAME='permit';" | Out-String
    if ($permitEnumAfter7 -ne $permitEnumBefore7) { Write-Host $permitEnumBefore7; Write-Host $permitEnumAfter7; throw 'Tras V7_90 el ENUM de permisos no volvio a su definicion previa.' }
    $leftover7 = Invoke-Mysql $itPw 'vinoteca_it' $schema $null "USE $schema; SELECT (SELECT COUNT(*) FROM permit_entity WHERE permit LIKE 'CAMPAIGN%' OR permit LIKE 'PROMOTION%') AS permisos, (SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA='$schema' AND TABLE_NAME IN ('campaigns','promotions','promotion_variants','promotion_scopes')) AS tablas;" | Out-String
    if ($leftover7 -notmatch '\|\s+0\s+\|\s+0\s+\|') { Write-Host $leftover7; throw 'V7_90 dejo permisos o tablas de la V7.' }
    Write-Host '   OK: V7_90 quito tablas, FK, permisos y valores del ENUM sin tocar los pedidos'
    Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sql6Dir 'V6_90__rollback.sql') $null | Out-Null
    $ordersAfterRollback6 = Get-OrdersFingerprint
    if ($ordersBefore6 -ne $ordersAfterRollback6) { throw 'Tras V6_90 los datos de orders u order_items no coinciden con los previos a V6_01.' }
    Write-Host '   OK: V6_90 quito las columnas y los CHECK sin tocar los datos previos'
    Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sql5Dir 'V5_90__rollback.sql') $null | Out-Null
    Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sql4Dir 'V4_90__rollback.sql') $null | Out-Null
    Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sql3Dir 'V3_90__rollback.sql') $null | Out-Null
    # V2_90 trae comentados los bloques de los CHECK opcionales (06A..06D), que solo
    # hay que descomentar si se aplicaron. Aca se aplicaron todos: se descomentan en
    # una copia temporal, sin tocar el archivo original.
    $rollback = Join-Path $env:TEMP 'V2_90__rollback_con_opcionales.sql'
    (Get-Content (Join-Path $sqlDir 'V2_90__rollback.sql')) -replace '^-- (ALTER TABLE \w+ DROP CHECK chk_(orders|stock_movements)_\w+;)$', '$1' |
        Set-Content -Path $rollback -Encoding utf8
    Invoke-Mysql $itPw 'vinoteca_it' $schema $rollback $null | Out-Null
    $script:lastLog = Join-Path $env:TEMP 'verify-schema-rolledback.log'
    if ((Invoke-SchemaTest) -eq 0) { throw 'Tras el rollback validate sigue pasando: el rollback no revirtio el esquema.' }
    Write-Host '   OK: tras el rollback validate vuelve a fallar'
    Apply $core
    Apply $optional
    Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sql3Dir $stage3) $null | Out-Null
    Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sql4Dir 'V4_01__birth_date.sql') $null | Out-Null
    Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sql5Dir 'V5_01__cart_transfers.sql') $null | Out-Null
    Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sql6Dir 'V6_01__order_price_history.sql') $null | Out-Null
    Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sql7Dir 'V7_01__campaigns_promotions.sql') $null | Out-Null
    Invoke-Mysql $itPw 'vinoteca_it' $schema (Join-Path $sql8Dir 'V8_01__campaign_email_on_publish.sql') $null | Out-Null
    Apply-V9
    Apply-V10
    Apply-V11
    Apply-V12
    $script:lastLog = Join-Path $env:TEMP 'verify-schema-reapplied.log'
    if ((Invoke-SchemaTest) -ne 0) { throw "validate falla tras reaplicar. Ver $script:lastLog" }
    Write-Host '   OK: reaplicados, validate pasa'
}

Write-Host "`nVERIFICACION COMPLETA. Base de desarrollo: no utilizada."
