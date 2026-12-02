# Etapa 7 - Campañas y promociones (scripts SQL manuales)

Estado: **propuesta verificada solo en una base descartable. NO ejecutada en la base de desarrollo.** Aplicarla allí requiere autorización explícita y un backup verificado.

## Archivos

| Orden | Archivo | Tipo | Efecto |
|---|---|---|---|
| 0 | `V7_00__prevalidacion.sql` | Solo lectura | Comprueba que la V6 está aplicada, que las tablas nuevas no existen, que `order_items.promotion_id` es `BIGINT` con signo y sin valores, que `offers`/`offer_products` siguen vacías y que `permit_entity.permit` es un ENUM nativo. Filas `BLOQUEO` impiden aplicar la V7 |
| 1 | `V7_01__campaigns_promotions.sql` | DDL aditivo | Crea `campaigns`, `promotions`, `promotion_variants` y `promotion_scopes` (con sus `CHECK`, claves únicas y foráneas), agrega la FK `order_items.promotion_id → promotions.id` (`ON DELETE SET NULL`) y anexa 14 valores al ENUM `permit_entity.permit`. No modifica ninguna fila |
| 2 | `V7_99__postvalidacion.sql` | Solo lectura | Confirma tablas, columnas, claves, `CHECK`, tipo/signo de la FK y los valores del ENUM. Filas con `FALTANTE` o `ERROR` = problema |
| — | `V7_90__rollback.sql` | DDL de reversa | Quita la FK, elimina las 4 tablas (con sus datos), borra los 14 permisos nuevos (y sus asignaciones a roles) y los quita del ENUM |

Requiere `etapa2` a `etapa6` ya aplicadas. **No** toca `offers` ni `offer_products`: su retiro (y el de los permisos `OFFER_*`) es una etapa posterior (V8).

## Orden de despliegue

1. Backup lógico completo y verificado.
2. `V7_00` (sin `BLOQUEO`), luego `V7_01` y `V7_99` (sin `FALTANTE` ni `ERROR`).
3. Recién entonces, iniciar la versión de la aplicación que usa las tablas: arranca con `ddl-auto=validate` y, al iniciar, `SecurityDataInitializer` inserta los permisos nuevos y los asigna a los roles (necesitan el ENUM ampliado por `V7_01`).

## Alcances de una promoción

- `promotion_variants`: variantes puntuales (y el precio de `FIXED_PRICE`, que es por variante).
- `promotion_scopes`: producto, categoría o marca completos, **una fila por alcance** (no por variante). Se resuelven al consultar los precios: los productos y variantes creados después, o movidos de categoría o marca, entran o salen solos. El `CHECK` exige que cada fila apunte a exactamente uno de producto, categoría o marca, y hay un índice único por promoción y destino.
- Una variante que coincide con varios alcances de la misma promoción se cuenta una sola vez (la consulta es `DISTINCT` por variante y promoción).

## Por qué el ENUM de permisos

`permit_entity.permit` es un `ENUM` nativo de MySQL. Insertar un valor no incluido falla (`Data truncated`) y la aplicación no arrancaría. `V7_01` toma la definición actual y le **anexa** los valores nuevos con SQL dinámico (`PREPARE`), sin reescribir los existentes; es re-ejecutable (si ya están, no hace nada). `V7_90` los quita exactamente igual después de borrar las filas que los usan.

## Reglas de datos que garantizan los `CHECK`

- `campaigns` / `promotions`: `end_at > start_at`.
- `campaigns`: la fecha y la cantidad del último envío de correo van juntas (ambas `NULL` o ambas con valor; cantidad ≥ 0).
- `promotions`: según el tipo, `PERCENT_OFF` (0 < valor ≤ 100), `AMOUNT_OFF` (valor > 0), `FIXED_PRICE` (sin valor general; el precio va por variante) y `BUY_X_PAY_Y` (`1 ≤ pay_qty < buy_qty`). Los campos que no corresponden al tipo deben ser `NULL`.
- `promotion_variants`: una variante una sola vez por promoción; `fixed_price` nulo o > 0.

La vigencia de las promociones dentro de la campaña, que la campaña tenga al menos una promoción para publicarse y que `FIXED_PRICE` tenga precio en todas sus variantes los valida la aplicación (MySQL no permite `CHECK` entre tablas).

## Zona horaria

Las fechas se guardan en hora de Argentina (las calcula la aplicación con su `Clock`); la zona de MySQL y la global no se modifican.
