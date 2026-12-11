# Precios, descuentos y total esperado en el checkout (etapa 2 de promociones)

El precio de cada línea sale de **un único motor** (`PricingEngine`, vía `PricingService`) y es el mismo en el carrito de
la cuenta, la vista previa del carrito de invitado y el checkout. El pedido guarda ese desglose congelado.

## Qué se guarda en el pedido

Por línea (`order_items`, migración V6, columnas nulables):

| Campo | Significado |
|---|---|
| `quantity` | unidades |
| `original_unit_price` | precio minorista de lista |
| `discount_amount` | descuento **total** de la línea |
| `subtotal` | importe **final y autoritativo** de la línea |
| `price_source` | `RETAIL`, `WHOLESALE` o `PROMOTION` |
| `promotion_id` | promoción aplicada (solo con origen `PROMOTION`; queda en nulo si la promoción se borra) |
| `promotion_name_snapshot`, `promotion_detail_snapshot` | nombre y tipo como texto («Fin de semana», «2x1»): no cambian si la promoción se edita o se borra |
| `unit_price` (existente) | precio unitario **efectivo** (`subtotal / cantidad`, 2 decimales): referencial y por compatibilidad |

Por pedido (`orders`): `items_original_total` (suma a precio de lista), `promotions_discount_total` (suma de descuentos) y
`total` (lo que se paga) con `items_original_total − promotions_discount_total = total`.

Ejemplo: 3 unidades de $10.000 con 2x1 → cantidad 3, lista $10.000, descuento $10.000, subtotal $20.000, total $20.000,
origen `PROMOTION`, «Fin de semana» / «2x1». `unit_price` queda en 6.666,67 (y 6.666,67 × 3 = 20.000,01: por eso
**nunca** se usa `unit_price` para mostrar descuentos ni para recalcular el subtotal).

## Reglas de coherencia

- Línea: `original_unit_price × quantity − discount_amount = subtotal`. Lo exige un `CHECK` de la base y también la
  entidad (`OrderItemEntity.assertPriceBreakdownIsConsistent`).
- `promotion_id` solo puede informarse con `price_source = PROMOTION`. Esa columna queda **fuera** de los `CHECK` (MySQL no
  admite en un `CHECK` columnas con clave foránea `ON DELETE SET NULL`, que le agregará la V7): la regla la valida la
  aplicación antes de guardar (`OrderItemEntity` y `OrderService`) y la comprueba `V6_99`.
- Pedido: `OrderEntity.assertDiscountBreakdownIsConsistent` y su `CHECK`.
- Que `items_original_total` sea la suma de las líneas lo garantiza la aplicación y lo verifica `V6_99`.

## Pedidos históricos

Quedan con las columnas nuevas en `NULL` (no se rellenan). Se muestran como siempre (cantidad, precio unitario guardado,
subtotal y total), en el detalle del pedido, el carrito, el checkout y el correo.

## `expectedTotal` en el checkout

`POST /api/carts/checkout?expectedTotal=20000.00`

- **Opcional en el servidor** (sin él, no se compara). La pantalla de checkout lo envía **siempre**, con el total que el
  cliente está viendo.
- Dentro de la transacción del checkout, después de los bloqueos y de validar la disponibilidad, el carrito se cotiza **una
  sola vez**; ese total se compara con `expectedTotal` y esas mismas cotizaciones son las que se guardan en el pedido.
- Si no coincide: **no se crea el pedido, no se descuenta stock y el carrito queda como estaba**. Respuesta `409`:
  `{"code":"CHECKOUT_PRICE_CHANGED","message":"…","expectedTotal":20000.00,"currentTotal":30000.00}`. La pantalla muestra los
  dos importes, recarga el carrito y deja confirmar de nuevo (con la misma clave de idempotencia: no hay pedido asociado).
- Un reintento idempotente de un pedido ya creado devuelve ese pedido (200) sin comparar totales. `expectedTotal` no forma
  parte del hash de idempotencia.
- Valores inválidos (negativo, más de 2 decimales, no numérico): `400`.

## Despliegue

`db/manual/etapa6` (`V6_01`, `V6_99`, rollback `V6_90`) se aplica **antes** de desplegar esta versión: la aplicación arranca con
`ddl-auto=validate` y no inicia sin las columnas. Requiere backup verificado.
Verificado el 2026-12-11 en solo lectura: las columnas de esta etapa **existen** en la base de desarrollo; la fecha de aplicación no está registrada aquí.
