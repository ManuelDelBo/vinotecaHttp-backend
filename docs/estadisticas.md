# Estadisticas

Datos (etapa V12) y endpoints del backend (V13.1). Los consumen dos paneles del frontend, con graficos: el del empleado (`/management/panel`, permiso `STATS_READ`) y el del administrador (`/management/finance-panel`, `PROFITABILITY_READ`). **No hay exportaciones.**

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

## Permisos

| Grupo | Permiso | Contenido |
|---|---|---|
| Operativas | `STATS_READ` (ADMIN, EMPLOYEE) | cantidades vendidas, pedidos, productos mas vendidos, categorias por volumen, stock y alertas, clientes y recurrencia, actividad comercial |
| Financieras | `PROFITABILITY_READ` (ADMIN) | facturacion, ticket promedio en dinero, costos, ganancias, margenes, rentabilidad por producto/categoria/proveedor, inventario a costo, compras y evolucion de costos |

Cada grupo tiene su controlador, servicio, consultas y DTOs: las consultas operativas no leen columnas de dinero.
`COST_READ` sigue igual (consulta operativa de costos de compra).

## Reglas economicas

Precios y costos incluyen IVA. Ganancia **bruta** = venta neta de descuentos (`order_items.subtotal`) - costo historico
(`unit_cost x quantity`). Margen = ganancia bruta / venta neta. No es ganancia neta. Un costo desconocido no es cero:
esas lineas se excluyen del margen y se informan aparte. `ESTIMATED_INITIAL_COST` es una estimacion, distinta de un
costo declarado o de una compra.

## Endpoints (todos GET)

### Periodo

`period` = `LAST_7_DAYS`, `LAST_30_DAYS`, `LAST_90_DAYS`, `CURRENT_MONTH` (por defecto), `CURRENT_YEAR`,
`PREVIOUS_YEAR`, `CUSTOM`. Solo con `CUSTOM` se envian `from` y `to` (`AAAA-MM-DD`, incluidos): `from <= to`, sin fechas
futuras y menos de 2 anios. Un parametro invalido responde 400.

| `period` | Se compara con |
|---|---|
| `CURRENT_MONTH`, `CURRENT_YEAR` | los mismos dias del mes o anio anterior (si ese mes es mas corto, hasta su ultimo dia) |
| `PREVIOUS_YEAR` | el anio completo anterior a ese |
| `LAST_*`, `CUSTOM` | el periodo inmediatamente anterior de igual duracion |

### Operativos: `/api/stats/operations` (`STATS_READ`)

| Ruta | Parametros | Contenido |
|---|---|---|
| `/summary` | periodo | ventas, unidades, compradores y pedidos por estado, actual y anterior, con variacion % |
| `/sales-history` | periodo | ventas y unidades por dia (hasta 31 dias), semana (hasta 6 meses) o mes |
| `/top` | `by`=`PRODUCT`,`CATEGORY`,`BRAND`; `limit` (10, max 100); periodo | mas vendidos por unidades |
| `/customers` | `limit` (10, max 100); periodo | compradores, recurrentes y mas frecuentes (nombre y apellido, sin email) |
| `/promotions` | periodo | promociones usadas, ventas y unidades |
| `/low-stock` | `page`, `size` (20, max 100) | variantes activas con stock <= minimo |
| `/idle-stock` | `page`, `size` | stock sin ventas en los ultimos 90 dias |
| `/stock-history` | `variantId` opcional; periodo | unidades segun las capturas diarias |

### Financieros: `/api/stats/finance` (`PROFITABILITY_READ`)

| Ruta | Parametros | Contenido |
|---|---|---|
| `/summary` | periodo | facturacion, ticket, descuentos y ganancia bruta por origen de costo |
| `/profitability` | `by`=`PRODUCT`,`CATEGORY`,`SUPPLIER`; `limit` (20, max 100); periodo | venta y ganancia bruta por grupo |
| `/promotions` | periodo | venta, descuento y ganancia bruta por promocion |
| `/inventory-value` | - | valorizacion actual a costo y a precio de lista |
| `/inventory-history` | periodo | valorizacion segun las capturas diarias (variantes activas) |
| `/cost-evolution` | `variantId` obligatorio; periodo | costo promedio, movimientos con costo y compras |

## Criterios de calculo

- **Venta**: pedido `PAID` con pago `APPROVED`, ubicada por `approved_at`. **Pedidos**: por `created_at`, con su estado
  actual; por eso `current.sales` y `current.orders.paid` pueden diferir.
- **Fechas aproximadas**: toda respuesta que depende de `approved_at` trae `dateQuality` (y `comparisonDateQuality`).
  Con `containsApproximateDates = true`, esas fechas se recuperaron de `created_at` y no son aprobaciones verificadas.
- **Origen del costo** (`byCostBasis`, siempre los cuatro, sin total que los sume):
  `INFORMED` = `DECLARED`, `PURCHASE` o `MIXED` de una variante cuyo costo inicial fue declarado;
  `ESTIMATED` = `ESTIMATED_INITIAL_COST` o `MIXED` de una variante cuyo costo inicial fue estimado;
  `UNVERIFIABLE` = `MIXED` sin origen inicial conocido; `MISSING` = sin costo (costo, ganancia y margen `null`).
  `salesSharePercent` es la cobertura sobre la venta del periodo.
- **Dimensiones**: lo guardado en la linea al vender. Sin dato: `unclassified` / `unclassifiedUnits` ("Sin datos
  historicos"). El ranking de productos si identifica las lineas anteriores por la variante vendida.
- **Promociones**: lineas con `price_source = PROMOTION`. `price_source` NULL = no se sabe si hubo promocion.
- **Descuentos**: solo de lineas con desglose (`linesWithoutDiscountData` cuenta las demas).
- **Variacion %**: `null` si el periodo anterior fue cero.
- **Stock inmovilizado**: variante y producto activos, stock > 0, sin ventas desde hoy - 90 dias; se excluyen las
  creadas dentro de ese plazo. `ageKnown = false`: no se conoce su fecha de alta.
- **Capturas**: `coverage` informa dias capturados y faltantes; no se reconstruye ningun dia.
- **Clientes anonimizados**: figuran como "Cliente anonimizado".
