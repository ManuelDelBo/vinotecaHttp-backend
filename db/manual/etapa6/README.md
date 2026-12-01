# Etapa 6 - Historial de precios y descuentos en los pedidos (scripts SQL manuales)

Estado: **propuesta verificada solo en una base descartable. NO ejecutada en la base de desarrollo.** Aplicarla allí requiere autorización explícita y un backup verificado.

## Archivos

| Orden | Archivo | Tipo | Efecto |
|---|---|---|---|
| 0 | `V6_00__prevalidacion.sql` | Solo lectura | Antes y después: base, estado de la V6, conteo exacto de todas las tablas, huella de todas las columnas previas de `orders` y `order_items` (global y por fila) y coherencia de importes. Su salida debe ser idéntica antes y después de `V6_01` |
| 1 | `V6_01__order_price_history.sql` | DDL aditivo | 6 columnas nulables en `order_items`, 2 en `orders` y 2 restricciones `CHECK`. No modifica ninguna fila existente |
| 2 | `V6_99__postvalidacion.sql` | Solo lectura | Confirma columnas, tipos y `CHECK`, y verifica la coherencia de importes (pedidos históricos y nuevos). Filas con `FALTANTE` o `ERROR` = problema |
| 3 | `V6_98__prueba_check_transaccional.sql` | Prueba (se revierte) | **No se ejecuta en la base de desarrollo** (decisión del responsable; los CHECK se probaron en base descartable). Opcional: `UPDATE` dentro de una transacción con `ROLLBACK` que demuestran que los `CHECK` aceptan lo coherente y rechazan lo incoherente. Solo `UPDATE`; no deja ningún cambio |
| — | `V6_90__rollback.sql` | DDL de reversa | Quita los `CHECK` y las 8 columnas. Solo se pierde el desglose de pedidos creados después |

Requiere `etapa2` a `etapa5` ya aplicadas. Si más adelante se aplica la V7 (clave foránea `order_items.promotion_id`), revertirla antes que esta.

## Orden de despliegue

1. Backup lógico completo y verificado.
2. `V6_01` y luego `V6_99` (sin `FALTANTE` ni `ERROR`).
3. Recién entonces, desplegar la versión de la aplicación que usa el desglose: arranca con `ddl-auto=validate` y no inicia sin las columnas.

## Pedidos históricos

Las columnas nuevas quedan en `NULL` (sin relleno). `NULL` significa «pedido anterior al desglose»: se muestra como hasta ahora con `unit_price`, `subtotal` y `total`. Cumplen los `CHECK` por la rama «todo NULL».

## Reglas de coherencia

- `order_items`: con desglose, `original_unit_price × quantity − discount_amount = subtotal`. `subtotal` es el importe final y autoritativo; `unit_price` (precio unitario efectivo en pedidos nuevos) **no interviene** en ninguna regla, porque con 2x1 puede diferir un centavo.
- `orders`: con desglose, `items_original_total − promotions_discount_total = total`.
- Que `items_original_total` sea la suma de las líneas no se puede validar con un `CHECK` (MySQL no permite consultar otras tablas): lo garantiza la aplicación y lo verifica `V6_99`.
- `promotion_id` queda fuera de los `CHECK`: MySQL no permite usar en un `CHECK` columnas con clave foránea `ON DELETE SET NULL`, que es la que le agregará la V7.
