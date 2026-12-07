# Etapa 10 - Ubicación geográfica de las direcciones (scripts SQL manuales)

Estado: **V10_01 y V10_02 aplicadas en la base de desarrollo (`corralon_db`) el 2026-12-03**, con backup verificado por restauración, postvalidación en OK, datos previos idénticos y el backend arrancado sobre el esquema nuevo. La reversa no se ejecutó. Cualquier otra base necesita la misma secuencia.

## Archivos

| Orden | Archivo | Tipo | Efecto |
|---|---|---|---|
| 0 | `V10_00__prevalidacion.sql` | Solo lectura | Estado de la V10, requisitos (`BLOQUEO` impide aplicar), conteo de todas las tablas y huellas de `addresses` y `orders` sin las columnas nuevas. Desde la sección 3 su salida es idéntica antes, después y tras la reversa |
| 1 | `V10_01__address_location.sql` | DDL aditivo | `addresses`: `province`, `country_code`, `latitude`, `longitude`, `location_confirmed_at` y 4 `CHECK`. No modifica filas |
| 2 | `V10_02__order_delivery_location.sql` | DDL aditivo | `orders`: `delivery_province`, `delivery_country_code`, `delivery_latitude`, `delivery_longitude` y 4 `CHECK`. No modifica filas |
| 3 | `V10_99__postvalidacion.sql` | Solo lectura | `FALTANTE` o `ERROR` = problema |
| — | `V10_90__rollback.sql` | **Reversa** | Quita las columnas. Se detiene si ya guardan datos, salvo `SET @v10_aceptar_perdida := 1;` en la misma sesión |

Requiere la V9 aplicada. Todas las columnas admiten `NULL`: las direcciones y los pedidos existentes no cambian y no se geocodifica nada.

## Reglas que la base hace cumplir

- En `addresses`, latitud, longitud y fecha de confirmación van las tres o ninguna.
- En `orders`, latitud y longitud van juntas o ninguna.
- Rangos válidos y país de dos letras mayúsculas.

## Orden de despliegue

La aplicación arranca con `ddl-auto=validate`: **la versión nueva no inicia sin las columnas.** La versión anterior sí arranca con ellas.

1. Detener el backend.
2. Backup lógico completo, verificado y restaurado de prueba.
3. `V10_00` (sin `BLOQUEO`) guardando la salida.
4. `V10_01`, `V10_02` y `V10_99` (sin `FALTANTE` ni `ERROR`).
5. `V10_00` otra vez: desde la sección 3 debe ser idéntica.
6. Compilar e iniciar la versión nueva.

Si `V10_02` fallara con `V10_01` aplicada, ejecutar `V10_90` (admite una aplicación parcial) y volver al paso 3.

## Reversa

1. Detener el backend y desplegar la versión anterior a la V10.
2. Backup verificado.
3. `V10_90`. Si informa que hay ubicaciones que se perderían, decidirlo antes de forzar.

`scripts/verify-schema.ps1` aplica, prueba, revierte y reaplica estos scripts en la instancia de pruebas.

## Comandos (desarrollo, PowerShell, desde la raíz del backend)

Con el backend detenido y autorización para modificar `corralon_db`. Cada línea se ejecuta sola; si una falla o informa `BLOQUEO`, `FALTANTE` o `ERROR`, no seguir. Los archivos temporales quedan en `/tmp` del contenedor.

```text
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
docker exec corralon-mysql sh -c 'MYSQL_PWD=$MYSQL_ROOT_PASSWORD mysqldump -uroot --single-transaction --routines --triggers --default-character-set=utf8mb4 --result-file=/tmp/pre-v10.sql corralon_db'
docker cp corralon-mysql:/tmp/pre-v10.sql "..\backups-db\corralon_db_pre-V10-aplicacion-$stamp.sql"
Get-Content "..\backups-db\corralon_db_pre-V10-aplicacion-$stamp.sql" -Tail 1
Get-FileHash "..\backups-db\corralon_db_pre-V10-aplicacion-$stamp.sql"
docker cp db/manual/etapa10/. corralon-mysql:/tmp/etapa10
docker exec corralon-mysql sh -c 'MYSQL_PWD=$MYSQL_ROOT_PASSWORD mysql -uroot --table --default-character-set=utf8mb4 corralon_db < /tmp/etapa10/V10_00__prevalidacion.sql' > v10_00_antes.txt
docker exec corralon-mysql sh -c 'MYSQL_PWD=$MYSQL_ROOT_PASSWORD mysql -uroot --default-character-set=utf8mb4 corralon_db < /tmp/etapa10/V10_01__address_location.sql'
docker exec corralon-mysql sh -c 'MYSQL_PWD=$MYSQL_ROOT_PASSWORD mysql -uroot --default-character-set=utf8mb4 corralon_db < /tmp/etapa10/V10_02__order_delivery_location.sql'
docker exec corralon-mysql sh -c 'MYSQL_PWD=$MYSQL_ROOT_PASSWORD mysql -uroot --table --default-character-set=utf8mb4 corralon_db < /tmp/etapa10/V10_99__postvalidacion.sql'
docker exec corralon-mysql sh -c 'MYSQL_PWD=$MYSQL_ROOT_PASSWORD mysql -uroot --table --default-character-set=utf8mb4 corralon_db < /tmp/etapa10/V10_00__prevalidacion.sql' > v10_00_despues.txt
```

Comparar `v10_00_antes.txt` y `v10_00_despues.txt` desde «3. conteo exacto» (deben ser iguales) y borrar ambos: no se versionan.
