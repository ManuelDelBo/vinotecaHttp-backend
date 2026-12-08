# Etapa 11 - Costos de compra y costo promedio ponderado (scripts SQL manuales)

Estado: **aplicada en la base de desarrollo el 2026-12-07** (`V11_01` a `V11_05`; 37 variantes con costo estimado).

## Archivos

| Orden | Archivo | Efecto |
|---|---|---|
| 0 | `V11_00__prevalidacion.sql` | Solo lectura: estado, requisitos (`BLOQUEO`), conteos y huellas de las tablas afectadas |
| 1 | `V11_01__variant_costs.sql` | `product_variants`: `initial_cost`, `initial_cost_source`, `average_cost`, `cost_source`, `cost_initialized_at`, `cost_initialized_by_user_id`, `initial_cost_eligible` |
| 2 | `V11_02__movement_costs.sql` | `stock_movements`: `unit_cost`, `average_cost_after`, `supplier_id`, `received_on` |
| 3 | `V11_03__order_item_costs.sql` | `order_items`: `unit_cost`, `unit_cost_source` |
| 4 | `V11_04__cost_permit.sql` | Agrega `COST_READ` y `PROFITABILITY_READ` al ENUM de permisos |
| 5 | `V11_05__estimated_initial_costs.sql` | Costo inicial automatico (65 % del precio de lista) a las variantes previas |
| 6 | `V11_99__postvalidacion.sql` | Solo lectura: `FALTANTE` o `ERROR` = problema |
| — | `V11_90__rollback.sql` | Reversa; se detiene si hay costos cargados despues de la estimacion automatica |

La unica escritura de datos es la V11_05, y solo en las columnas de costo: no cambia stock ni precios ni crea movimientos.

## Significado

- `average_cost` `NULL` = costo desconocido. Los costos incluyen IVA.
- `initial_cost` / `initial_cost_source`: primer costo (`ESTIMATED_INITIAL_COST` o `DECLARED`); las compras no lo cambian.
- `initial_cost_eligible`: 1 en las variantes que existian al aplicar la V11 (unicas con carga inicial del 65 %), 0 en las nuevas.
- `cost_source`: `ESTIMATED_INITIAL_COST` (V11_05), `DECLARED` (alta de la variante), `PURCHASE`, `MIXED`.
- Una recepcion de compra es un movimiento `ENTRY` con `received_on`.

## Orden de despliegue

El backend nuevo **no arranca sin la V11** (`ddl-auto=validate`); el anterior si arranca con ella.

1. Detener el backend.
2. Backup logico completo, verificado y restaurado de prueba (fuera de los repositorios).
3. `V11_00` guardando la salida.
4. `V11_01` a `V11_05` y `V11_99`. El backend sigue detenido: una variante creada despues no recibe el 65 %.
5. `V11_00` otra vez: desde la seccion 3 debe ser identica.
6. Iniciar el backend nuevo (inserta `COST_READ`, para ADMIN y EMPLOYEE, y `PROFITABILITY_READ`, solo ADMIN).
7. Cerrar sesion y volver a entrar,.

## Cambios respecto de la primera version (nunca aplicada)

- `V11_05`: la carga del 65 % es automatica (antes se hacia desde una pantalla); origen `ESTIMATED_INITIAL_COST`.
- Columnas `initial_cost_eligible`, `initial_cost` e `initial_cost_source`.
- `COST_MANAGE` (solo ADMIN) se reemplazo por `COST_READ` (operativo) y `PROFITABILITY_READ` (rentabilidad).

## Comandos (PowerShell, desde la raiz del backend, solo con autorizacion)

```text
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
docker exec corralon-mysql sh -c 'MYSQL_PWD=$MYSQL_ROOT_PASSWORD mysqldump -uroot --single-transaction --routines --triggers --default-character-set=utf8mb4 --result-file=/tmp/pre-v11.sql corralon_db'
docker cp corralon-mysql:/tmp/pre-v11.sql "..\backups-db\corralon_db_pre-V11-$stamp.sql"
Get-Content "..\backups-db\corralon_db_pre-V11-$stamp.sql" -Tail 1
Get-FileHash "..\backups-db\corralon_db_pre-V11-$stamp.sql"
docker cp db/manual/etapa11/. corralon-mysql:/tmp/etapa11
docker exec corralon-mysql sh -c 'MYSQL_PWD=$MYSQL_ROOT_PASSWORD mysql -uroot --table --default-character-set=utf8mb4 corralon_db < /tmp/etapa11/V11_00__prevalidacion.sql' > v11_00_antes.txt
docker exec corralon-mysql sh -c 'cd /tmp/etapa11 && for f in V11_01* V11_02* V11_03* V11_04* V11_05*; do MYSQL_PWD=$MYSQL_ROOT_PASSWORD mysql -uroot --default-character-set=utf8mb4 corralon_db < $f || exit 1; echo ok $f; done'
docker exec corralon-mysql sh -c 'MYSQL_PWD=$MYSQL_ROOT_PASSWORD mysql -uroot --table --default-character-set=utf8mb4 corralon_db < /tmp/etapa11/V11_99__postvalidacion.sql'
docker exec corralon-mysql sh -c 'MYSQL_PWD=$MYSQL_ROOT_PASSWORD mysql -uroot --table --default-character-set=utf8mb4 corralon_db < /tmp/etapa11/V11_00__prevalidacion.sql' > v11_00_despues.txt
```

La primera linea del dump (`Tail 1`) debe decir `Dump completed`. Los `.txt` se comparan y se borran.

### Restaurar el backup

Con el backend detenido:

```text
docker cp "..\backups-db\corralon_db_pre-V11-AAAAMMDD-HHMMSS.sql" corralon-mysql:/tmp/restore.sql
docker exec corralon-mysql sh -c 'MYSQL_PWD=$MYSQL_ROOT_PASSWORD mysql -uroot -e "DROP DATABASE corralon_db; CREATE DATABASE corralon_db CHARACTER SET utf8mb4;" && MYSQL_PWD=$MYSQL_ROOT_PASSWORD mysql -uroot --default-character-set=utf8mb4 corralon_db < /tmp/restore.sql'
```
