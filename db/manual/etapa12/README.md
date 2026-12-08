# Etapa 12 - Datos historicos, inventario y permisos para estadisticas (scripts SQL manuales)

Estado: **aplicada en la base de desarrollo `corralon_db` el 08/12/2026** (`V12_01` a `V12_07`, sin errores; no se
ejecuto `V12_90`).

## Aplicacion del 08/12/2026

Backups y registros en `backups-db` (junto a la carpeta del backend, fuera de los repositorios; contienen datos
personales):

| Que | Archivo o carpeta |
|---|---|
| Backup previo (restaurado de prueba: 29 tablas identicas) | `corralon_db_pre-V12-20261208-002212.sql` y `.sha256` |
| Backup posterior | `corralon_db_post-V12-20261208-002318.sql` y `.sha256` |
| Registros: prevalidacion, salida de cada script, postvalidacion y huellas | `v12-registros-20261208-002212` |

Resultado: `V12_99` sin `FALTANTE` ni `ERROR`; huellas de las tablas previas identicas; 15 pagos con fecha recuperada,
1 variante con fecha de alta, 33 lineas sin snapshot y stock minimo 10. Despues, el primer arranque del backend nuevo
asigno `STATS_READ` (solo cambiaron `permit_entity` y `role_permits`) y capturo las 38 variantes (`LATE`).

## Archivos

| Orden | Archivo | Efecto |
|---|---|---|
| 0 | `V12_00__prevalidacion.sql` | Solo lectura: estado, requisitos (`BLOQUEO`), conteos y huellas |
| 1 | `V12_01__payment_approval.sql` | `payments`: `approved_at`, `approved_at_source` |
| 2 | `V12_02__sales_snapshots.sql` | `order_items`: producto, categoria, marca, proveedor y campania al vender |
| 3 | `V12_03__creation_dates.sql` | `products.created_at`, `product_variants.created_at` |
| 4 | `V12_04__stock_settings.sql` | Tabla `stock_settings` con una fila: stock minimo 10 |
| 5 | `V12_05__inventory_snapshots.sql` | Tablas `inventory_snapshots` e `inventory_snapshot_runs` |
| 6 | `V12_06__stats_permit.sql` | Agrega `STATS_READ` al ENUM de permisos |
| 7 | `V12_07__historical_data.sql` | Fecha de aprobacion de pagos previos y alta de variantes con costo declarado |
| 8 | `V12_99__postvalidacion.sql` | Solo lectura: `FALTANTE` o `ERROR` = problema |
| — | `V12_90__rollback.sql` | Reversa; se detiene si hay datos registrados despues de la migracion |

La unica escritura sobre datos previos es la V12_07, y solo en columnas nuevas: no cambia estados, importes, stock,
costos ni precios, y no borra nada. El significado de cada dato esta en `docs/estadisticas.md`.

## Orden de despliegue

El backend nuevo **no arranca sin la V12** (`ddl-auto=validate`). El anterior valida con el esquema migrado, pero
despues de que el nuevo inserte `STATS_READ` no conoce ese permiso: para volver atras ejecutar `V12_90` (o quitar esa
fila de `permit_entity` y `role_permits`).

1. Detener el backend.
2. Backup logico completo y verificado (fuera de los repositorios), probado en una base aislada.
3. `V12_00` guardando la salida.
4. `V12_01` a `V12_07` y `V12_99`. Si algo falla, detenerse.
5. `V12_00` otra vez: desde la seccion 3 debe ser identica.
6. Iniciar el backend nuevo: inserta `STATS_READ` (ADMIN y EMPLOYEE) y toma la primera captura del inventario.
7. Cerrar sesion y volver a entrar (los permisos viajan en el token).

## Comandos (PowerShell, desde la raiz del backend)

```text
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
docker exec corralon-mysql sh -c 'MYSQL_PWD=$MYSQL_ROOT_PASSWORD mysqldump -uroot --single-transaction --routines --triggers --default-character-set=utf8mb4 --result-file=/tmp/pre-v12.sql corralon_db'
docker cp corralon-mysql:/tmp/pre-v12.sql "..\backups-db\corralon_db_pre-V12-$stamp.sql"
Get-Content "..\backups-db\corralon_db_pre-V12-$stamp.sql" -Tail 1
Get-FileHash "..\backups-db\corralon_db_pre-V12-$stamp.sql"
docker cp db/manual/etapa12/. corralon-mysql:/tmp/etapa12
docker exec corralon-mysql sh -c 'MYSQL_PWD=$MYSQL_ROOT_PASSWORD mysql -uroot --table --default-character-set=utf8mb4 corralon_db < /tmp/etapa12/V12_00__prevalidacion.sql' > v12_00_antes.txt
docker exec corralon-mysql sh -c 'cd /tmp/etapa12 && for f in V12_01* V12_02* V12_03* V12_04* V12_05* V12_06* V12_07*; do MYSQL_PWD=$MYSQL_ROOT_PASSWORD mysql -uroot --default-character-set=utf8mb4 corralon_db < $f || exit 1; echo ok $f; done'
docker exec corralon-mysql sh -c 'MYSQL_PWD=$MYSQL_ROOT_PASSWORD mysql -uroot --table --default-character-set=utf8mb4 corralon_db < /tmp/etapa12/V12_99__postvalidacion.sql'
docker exec corralon-mysql sh -c 'MYSQL_PWD=$MYSQL_ROOT_PASSWORD mysql -uroot --table --default-character-set=utf8mb4 corralon_db < /tmp/etapa12/V12_00__prevalidacion.sql' > v12_00_despues.txt
```

La ultima linea del dump (`Tail 1`) debe decir `Dump completed`. Los `.txt` se comparan y se borran.

### Restaurar el backup

Con el backend detenido:

```text
docker cp "..\backups-db\corralon_db_pre-V12-AAAAMMDD-HHMMSS.sql" corralon-mysql:/tmp/restore.sql
docker exec corralon-mysql sh -c 'MYSQL_PWD=$MYSQL_ROOT_PASSWORD mysql -uroot -e "DROP DATABASE corralon_db; CREATE DATABASE corralon_db CHARACTER SET utf8mb4;" && MYSQL_PWD=$MYSQL_ROOT_PASSWORD mysql -uroot --default-character-set=utf8mb4 corralon_db < /tmp/restore.sql'
```
