# Base de datos para estadisticas (etapa V12)

Esta etapa guarda los datos que las estadisticas van a necesitar. **Todavia no hay endpoints ni pantallas de
estadisticas.**

## Ventas

- Una venta es un pago `APPROVED`. Su fecha de referencia es `payments.approved_at`.
- `approved_at_source`: `RECORDED` (registrada al aprobar) o `RECOVERED_FROM_CREATED_AT` (pago anterior a la V12: se
  tomo `created_at`; no es un dato registrado en su momento).
- `approved_at` se escribe una sola vez (`PaymentEntity.approve`). Una segunda aprobacion o un cambio posterior de
  estado no la modifican. Hoy un pedido no se puede pagar dos veces. Las cancelaciones posteriores se deben filtrar
  por el estado del pedido, no borrando la fecha.
- `order_items` guarda producto, categoria, marca, proveedor principal y campania (id y nombre) al crear el pedido.
  `snapshot_recorded_at` NULL = linea anterior: se desconoce, no se reconstruye con los datos actuales del producto.
  Con fecha y campania NULL = venta sin campania.
- Proveedor: criterio `CURRENT` (proveedor principal al vender). No hay trazabilidad por lote.

## Fechas de alta

`products.created_at` y `product_variants.created_at`. NULL = desconocida. Las variantes con costo `DECLARED` tomaron
la fecha de esa carga (ocurre solo al crearlas); no habia otra fuente confiable.

## Stock minimo

`stock_settings` (una fila). Una variante activa con `stock <= minimo` necesita reposicion. Inicial: 10.
`GET /api/stock-settings` (`STOCK_READ`), `PUT` solo administradores. No hay minimo por variante.

## Captura diaria del inventario

`inventory_snapshots`: una fila por variante y fecha (incluidas las inactivas, con `variant_active = 0`): stock, costo
promedio, valor a costo (NULL si el costo se desconoce), precio y valor potencial de venta.
`inventory_snapshot_runs`: `SUCCESS`, `FAILED` o `MISSED`.

- Se intenta a las 00:00 de Argentina, al arrancar el backend y cada 15 minutos. Repetir no duplica ni sobrescribe.
- `timing = LATE`: se tomo mas de 15 minutos despues de las 00:00; refleja la hora de `captured_at`.
- Un dia que termino sin captura queda `MISSED`. No se completa ni se copia el dia anterior.
- Las alertas operativas solo consideran variantes activas.

## Fechas y zona horaria

Las columnas `DATETIME` guardan **hora de pared de Argentina** (`AppTime.now()`), y `DATE` (`snapshot_date`,
`received_on`, nacimiento) son fechas de negocio argentinas. Ninguna se convierte al leerla. El unico instante UTC es
el vencimiento de los tokens JWT. La base de desarrollo corre en UTC: no usar `NOW()` ni `CURDATE()` para comparar con
estas columnas; pasar la fecha desde la aplicacion. Los datos anteriores no se modificaron (se grabaron desde un equipo
en hora argentina).

## Permisos para las estadisticas futuras

| Grupo | Permiso | Contenido |
|---|---|---|
| Operativas | `STATS_READ` (ADMIN, EMPLOYEE) | cantidades vendidas, pedidos, productos mas vendidos, categorias por volumen, stock y alertas, clientes y recurrencia, actividad comercial |
| Financieras | `PROFITABILITY_READ` (ADMIN) | facturacion, ticket promedio en dinero, costos, ganancias, margenes, rentabilidad por producto/categoria/proveedor, inventario a costo, compras y evolucion de costos |

Conviene dos controladores separados, uno por permiso, para que un dato monetario no se filtre en una respuesta
operativa. `COST_READ` sigue igual (consulta operativa de costos de compra).

## Reglas economicas

Precios y costos incluyen IVA. Ganancia **bruta** = venta neta de descuentos (`order_items.subtotal`) - costo historico
(`unit_cost x quantity`). Margen = ganancia bruta / venta neta. No es ganancia neta. Un costo desconocido no es cero:
esas lineas se excluyen del margen y se informan aparte. `ESTIMATED_INITIAL_COST` es una estimacion, distinta de un
costo declarado o de una compra.
