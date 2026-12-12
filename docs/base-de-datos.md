# Base de datos

Modelo de datos, scripts SQL, entornos y respaldos. Para el código que usa estas tablas, ver [arquitectura.md](arquitectura.md).

Estado verificado el 2026-12-11 contra el código y, en solo lectura, contra la base de desarrollo (MySQL 8.0.46). Desde el 2026-12-11 se llama `vinoteca_bd`; `corralon_db` es una copia idéntica que se conserva como respaldo.

## Cómo se administra el esquema

La aplicación **no crea ni modifica tablas**. En `application.yaml`:

```yaml
spring.jpa.hibernate.ddl-auto: validate
```

`validate` hace que, al arrancar, Hibernate compare cada entidad con la tabla real y **se niegue a iniciar** si falta una tabla o columna, o si el tipo no coincide. Nunca altera la base. Consecuencias:

- Un backend nuevo **no arranca** contra una base a la que le faltan scripts (el error es del estilo `Schema-validation: missing column …`).
- Los cambios de esquema son scripts SQL revisados y aplicados **a mano**, con respaldo, en `db/manual/etapaN/`.
- Nada de lo que se ejecute en pruebas toca la base de desarrollo (ver [entornos](#entornos)).

Los valores de las columnas ENUM de permisos (`permit_entity.permit`) y de tipos de notificación (`notifications.type`) son ENUM nativos de MySQL: un valor nuevo en el código requiere un script que lo agregue, como hicieron las etapas 7, 11, 12 y 14.

## Modelo general

38 tablas. Los nombres de columnas y restricciones exactos salen de las entidades (`features/*/entity`) y de los scripts.

| Grupo | Tablas | Qué guardan |
|---|---|---|
| Usuarios y seguridad | `users`, `credentials_entity`, `role_entity`, `permit_entity`, `credentials_roles`, `role_permits`, `email_verification_tokens`, `addresses` | Cuentas, credenciales, roles y permisos, tokens de verificación (solo el hash) y direcciones con ubicación |
| Catálogo | `products`, `product_variants`, `product_images`, `categories`, `brands`, `suppliers` | Productos con variantes (presentaciones), imágenes en Cloudinary y sus clasificaciones |
| Stock y costos | `stock_movements`, `stock_settings`, `inventory_snapshots`, `inventory_snapshot_runs` | Movimientos trazables, umbral de stock bajo y capturas diarias del inventario |
| Precios | `campaigns`, `promotions`, `promotion_variants`, `promotion_scopes`, `offers`, `offer_products` | Campañas y promociones; `offers` es el módulo anterior, sin uso en el frontend |
| Carrito y pedidos | `carts`, `cart_items`, `cart_transfers`, `orders`, `order_items` | Carritos, fusión del carrito de invitado (idempotencia) y pedidos con precios, costos y datos del producto congelados |
| Pagos | `payments`, `payment_reviews`, `transfer_settings`, `mp_orders`, `mp_transactions`, `mp_adjustments`, `mp_webhook_events` | Un pago por pedido, revisiones del personal, datos de cobro, y el rastro de Mercado Pago (órdenes, transacciones, reembolsos y contracargos, avisos recibidos) |
| Notificaciones | `notifications` | Avisos internos para clientes y para el personal |
| Imágenes | `cloudinary_pending_deletions` | Recursos de Cloudinary pendientes de eliminar |

### Relaciones principales

```
users ──< addresses, carts, orders, cart_transfers, email_verification_tokens
users ──1:1── credentials_entity ──>< role_entity ──>< permit_entity   (por credentials_roles y role_permits)

brands, categories, suppliers ──< products ──< product_variants ──< product_images (de products)
product_variants ──< cart_items >── carts
product_variants ──< stock_movements >── orders / order_items / suppliers / users
product_variants ──< inventory_snapshots

campaigns ──< promotions ──< promotion_variants >── product_variants
                       └──< promotion_scopes   >── products | categories | brands

orders ──< order_items   (guardan producto, categoría, marca, proveedor y campaña tal como eran)
orders ──1:1── payments ──< payment_reviews
payments ──< mp_orders ──< mp_transactions;  payments ──< mp_adjustments
orders ──< notifications >── users
```

Reglas que se apoyan en restricciones de la base (no solo en el código): stock `>= 0`, cantidad `> 0` en los ítems, clave de idempotencia única por pedido, claves foráneas compuestas pedido–ítem en los movimientos, `CHECK` de coherencia de importes y de ubicación.

Convención de fechas: las columnas `DATETIME` guardan **hora local de Argentina**, no UTC. El `NOW()` de MySQL no es la hora del negocio.

## Scripts SQL

`db/manual/etapaN/` contiene, por etapa, un `README.md` (estado, orden y advertencias) y scripts con prefijo `VN_`:

| Sufijo | Tipo |
|---|---|
| `_00__prevalidacion` | Solo lectura. Comprueba requisitos y registra el estado previo; una fila `BLOQUEO` impide aplicar |
| `_01…_0N` | Cambio de esquema o de datos |
| `_99__postvalidacion` | Solo lectura. Una fila `FALTANTE` o `ERROR` es un problema |
| `_90__rollback` | Reversa. No recupera datos; los destructivos piden `SET @confirmar_borrado = 'SI';` |
| `_98__…` | Pruebas que solo se corren en una base descartable |

### Etapas y orden de ejecución

Se aplican **en orden numérico** y cada una requiere las anteriores. El `README` de cada etapa es la referencia de sus archivos y advertencias.

| Etapa | Contenido | Más información |
|---|---|---|
| 2 | Pedidos con vencimiento e idempotencia, instantánea de la dirección y de los ítems, stock trazable, restricciones (`V2_06A–D` son opcionales) | [README](../db/manual/etapa2/README.md) |
| 3 | Verificación de correo | [README](../db/manual/etapa3/README.md) |
| 4 | Fecha de nacimiento | [README](../db/manual/etapa4/README.md) |
| 5 | Fusión del carrito de invitado (`cart_transfers`) | [README](../db/manual/etapa5/README.md) |
| 6 | Historial de precios y descuentos en los pedidos | [README](../db/manual/etapa6/README.md) |
| 7 | Campañas y promociones | [README](../db/manual/etapa7/README.md) |
| 8 | Correo al publicar una campaña | [README](../db/manual/etapa8/README.md) |
| 9 | Imágenes en Cloudinary (`V9_01`, `V9_02` independientes) | [README](../db/manual/etapa9/README.md) |
| 10 | Ubicación de direcciones y de la entrega | [README](../db/manual/etapa10/README.md) |
| 11 | Costos y costo promedio ponderado | [README](../db/manual/etapa11/README.md) |
| 12 | Estadísticas: fecha de aprobación, instantáneas de ventas e inventario, umbral de stock | [README](../db/manual/etapa12/README.md) |
| 13 | Regularización de datos simulados **de la base de desarrollo** (solo datos, sin cambios de esquema) | [README](../db/manual/etapa13/README.md) |
| 14 | Permiso `PAYMENT_CONFIRM` | [README](../db/manual/etapa14/README.md) |
| 15 | Datos de cobro por transferencia | [README](../db/manual/etapa15/README.md) |
| 16 | Aviso y baja de transferencias | [README](../db/manual/etapa16/README.md) |
| 17 | Confirmación manual de pagos y avisos internos | [README](../db/manual/etapa17/README.md) |
| 18 | Cancelaciones en el historial de pagos | [README](../db/manual/etapa18/README.md) |
| 19 | Avisos internos para clientes | [README](../db/manual/etapa19/README.md) |
| 20 | Mercado Pago (`mp_*`) | [README](../db/manual/etapa20/README.md) |

Secuencia dentro de una etapa: `_00` (guardar la salida) → respaldo verificado → scripts de cambio → `_99` → `_00` otra vez (desde la sección de huellas debe coincidir con la anterior) → recién entonces iniciar el backend nuevo.

### Estado en la base de desarrollo

Comprobado el 2026-12-11 en solo lectura: la base `corralon_db` (hoy `vinoteca_bd`) tiene los 38 objetos esperados y las columnas, tablas y valores de ENUM característicos de las etapas 2 a 20, y el backend actual arranca contra ella con `validate`.

Los `README` de las etapas **2 a 8** y el de la **20** conservan el estado que tenían cuando se escribieron («no ejecutada», «pendiente»): son un registro histórico y no se reescribieron. Las etapas 9 a 19 registran sus fechas de aplicación (3, 7 y 8 de diciembre de 2026).

## Entornos

| | Desarrollo | Integración y esquema (pruebas) |
|---|---|---|
| Servidor | El `mysql` de `compose.yaml` (contenedor `corralon-mysql`, `localhost:3307`) o un MySQL local propio | Un `mysqld` **exclusivo**, `127.0.0.1:3316`, creado fuera del repositorio (`%USERPROFILE%\mysql-it`) |
| Esquema | `vinoteca_bd` (valor por defecto de `DB_NAME`) | `corralon_it_test` (integración) y `corralon_it_schema_test` (verificación del esquema) |
| Cómo se arma el esquema | Scripts de `db/manual/`, a mano | Integración: Hibernate lo crea y lo borra (`create-drop`). Verificación: línea base + scripts + `validate` |
| Quién lo usa | La aplicación y el desarrollador | Las pruebas de integración y `scripts/verify-schema.ps1` |

Las pruebas de integración usan `IntegrationTestDatabase`, que **rechaza** cualquier base que no sea `127.0.0.1`/`localhost`, use los puertos 3306 o 3307, no termine en `_test`, use el usuario `root` o no tenga `IT_DB_PASSWORD`. Por eso nunca pueden tocar la base de desarrollo. Detalle en [pruebas-integracion.md](pruebas-integracion.md).

No hay un entorno de producción documentado: el despliegue sigue el mismo procedimiento de scripts y respaldo.

## Respaldo y restauración

Reglas:

1. Hacer el respaldo **con el backend detenido** y **antes** de cada script de cambio.
2. Guardarlo **fuera de los repositorios** (contiene datos personales). La carpeta usada en este proyecto es `backups-db`, hermana de la del backend.
3. Verificarlo: la última línea del volcado debe decir `Dump completed`, y se guarda su hash SHA-256. Idealmente, restaurarlo en una base aislada y comparar las tablas.

Comandos usados en las etapas 12 a 19 (PowerShell, desde la raíz del backend; el contenedor tiene la contraseña de root en su entorno, así que no se escribe en ningún comando):

```powershell
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
docker exec corralon-mysql sh -c 'MYSQL_PWD=$MYSQL_ROOT_PASSWORD mysqldump -uroot --single-transaction --routines --triggers --events --default-character-set=utf8mb4 --result-file=/tmp/respaldo.sql vinoteca_bd'
docker cp corralon-mysql:/tmp/respaldo.sql "..\backups-db\vinoteca_bd_pre-VN-$stamp.sql"
Get-Content "..\backups-db\vinoteca_bd_pre-VN-$stamp.sql" -Tail 1
Get-FileHash "..\backups-db\vinoteca_bd_pre-VN-$stamp.sql"
```

Para restaurar (con el backend detenido). **Borra la base actual y la reemplaza por el respaldo:**

```powershell
docker cp "..\backups-db\vinoteca_bd_pre-VN-AAAAMMDD-HHMMSS.sql" corralon-mysql:/tmp/restore.sql
docker exec corralon-mysql sh -c 'MYSQL_PWD=$MYSQL_ROOT_PASSWORD mysql -uroot -e "DROP DATABASE vinoteca_bd; CREATE DATABASE vinoteca_bd CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;" && MYSQL_PWD=$MYSQL_ROOT_PASSWORD mysql -uroot --default-character-set=utf8mb4 vinoteca_bd < /tmp/restore.sql'
```

Si usás un MySQL local en lugar del contenedor, el equivalente es `mysqldump` y `mysql` con tu propio usuario. Las imágenes **no** están en la base: viven en Cloudinary y se respaldan aparte ([imagenes-cloudinary.md](imagenes-cloudinary.md)).

## Limitaciones conocidas

- **No hay un instalador único desde cero.** `db/manual/etapa2/baseline/` contiene una línea base *reconstruida* (el esquema previo a la etapa 2) y datos de ejemplo, y `scripts/verify-schema.ps1` la usa junto con los scripts de las **etapas 2 a 12** en una base descartable. Las etapas 13 a 20 no están cubiertas por ese script. Aplicar todo en una base nueva no se verificó de punta a punta; la etapa 13 corrige datos de la base de desarrollo y **no corresponde** aplicarla en una base nueva.
- El estado de las etapas 2 a 8 y 20 en `vinoteca_bd` se infiere por la presencia de sus objetos, no por un registro de aplicación: no hay una tabla de versiones de esquema.
- Hay otra forma de tener un esquema para probar: restaurar un respaldo de `vinoteca_bd` (ver arriba).
