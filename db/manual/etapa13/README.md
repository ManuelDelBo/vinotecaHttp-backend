# V13.4 — Auditoría y regularización de datos históricos simulados

**Estado: APLICADA sobre `corralon_db` el 08/12/2026** (ver sección 8). Las secciones 2 y 5 describen el estado previo. Auditoría del 08/12/2026 en solo lectura; el script y el
rollback se probaron en una copia aislada, ya eliminada. Versión simplificada: sin tablas nuevas ni cambios de esquema.

| Archivo | Para qué |
|---|---|
| `V13_01__regularizacion_datos_simulados.sql` | Guardas, respaldo, regularización y controles |
| `V13_90__rollback.sql` | Restaura los valores anteriores, escritos en el propio script |
| `INFORME_VALORES.md` | Cada valor anterior y posterior |

## 1. Qué representa cada importe

| Concepto | Dónde está | Significado |
|---|---|---|
| Precio original | `order_items.original_unit_price` | Precio minorista de lista, por unidad |
| Descuento | `order_items.discount_amount` | Total de la línea: lista × cantidad − neto. Incluye promoción **y precio mayorista** |
| Importe neto | `order_items.subtotal` | Lo cobrado por la línea. Es el dato autoritativo |
| Total del pedido | `orders.total` | Suma de los netos |
| Pago aprobado | `payments.amount` | Dinero cobrado |
| Lista y descuento del pedido | `orders.items_original_total`, `promotions_discount_total` | Sumas de las líneas (el segundo incluye mayorista pese a su nombre) |

**Facturación = suma de `subtotal`**, ya neta. El descuento se informa aparte y no se vuelve a restar.
`unit_price` es solo referencia (neto / cantidad).

## 2. Resultado de la auditoría

- 25 pedidos: **15 pagados con pago aprobado** (21 líneas) y 10 cancelados (fuera de las ventas, no se tocan).
- **Sin diferencias**: en los 15, suma de líneas = total = pago. Total $1.066.100. El desglose existente cierra.
- 20 líneas sin costo; 1 (la 33) con $33.800 marcado como estimado.
- 16 líneas (12 pedidos) sin desglose de precio.
- 21 líneas sin categoría, marca ni proveedor guardados; 4 sin nombre de producto (líneas 5 a 8).
- 15 pagos con `approved_at = created_at` y origen `RECOVERED_FROM_CREATED_AT`.
- 38 variantes con costo: 35 estimadas y 3 combinadas con compras. 1 captura de inventario (08/12).
- 3 promociones usadas, todas creadas desde el 01/12. La tabla `offers` está vacía.

## 3. Revisión de las 21 líneas

Faltantes: **C** costo · **D** desglose · **S** categoría, marca y proveedor · **N** nombre.
Importes en pesos. "Lista" y "Costo u." son por unidad.

| Línea | Pedido | Fecha | Producto (variante) | Cant. | Falta | Lista | Desc. | Neto | Tipo | Costo u. | Costo | Ganancia | Categoría / Marca / Proveedor | Campaña |
|--:|--:|---|---|--:|---|--:|--:|--:|---|--:|--:|--:|---|---|
| 5 | 3 | 12/06 | Zuccardi Q Cabernet (750ml) | 2 | C D S N | 12.500 | 0 | 25.000 | Minorista | 8.906,25 | 17.812,50 | 7.187,50 | Cabernet S. / Zuccardi / Viñedos del Valle | — |
| 6 | 3 | 12/06 | Zuccardi Q Cabernet (1l) | 3 | C D S N | 15.000 | 0 | 45.000 | Minorista | 9.750 | 29.250 | 15.750 | Cabernet S. / Zuccardi / Viñedos del Valle | — |
| 7 | 4 | 12/06 | Zuccardi Q Cabernet (750ml) | 20 | C D S N | 12.500 | **30.000** | 220.000 | **Mayorista** | 8.906,25 | 178.125 | 41.875 | Cabernet S. / Zuccardi / Viñedos del Valle | — |
| 8 | 4 | 12/06 | Zuccardi Q Cabernet (1l) | 3 | C D S N | 15.000 | 0 | 45.000 | Minorista | 9.750 | 29.250 | 15.750 | Cabernet S. / Zuccardi / Viñedos del Valle | — |
| 9 | 5 | 11/11 | Rutini Encuentro Malbec (750ml) | 1 | C D S | 12.000 | 0 | 12.000 | Minorista | 7.800 | 7.800 | 4.200 | Malbec / Rutini / Los Aromos | — |
| 10 | 5 | 11/11 | Zuccardi Serie A Torrontés (2L) | 6 | C D S | 3.500 | 0 | 21.000 | Minorista | 2.275 | 13.650 | 7.350 | Torrontés / Zuccardi / Alto Horizonte | — |
| 11 | 6 | 12/11 | A. Zapata Malbec Alta (1l) | 1 | C D S | 8.000 | 0 | 8.000 | Minorista | 5.200 | 5.200 | 2.800 | Malbec / Catena Zapata / Los Aromos | — |
| 13 | 8 | 12/11 | Zuccardi Serie A Torrontés (1L) | 2 | C D S | 2.000 | 0 | 4.000 | Minorista | 1.300 | 2.600 | 1.400 | Torrontés / Zuccardi / Alto Horizonte | — |
| 17 | 12 | 15/11 | A. Zapata Chardonnay (750ml) | 1 | C D S | 21.000 | 0 | 21.000 | Minorista | 13.650 | 13.650 | 7.350 | Chardonnay / Catena Zapata / Viñedos del Valle | — |
| 18 | 13 | 16/11 | A. Zapata Malbec Alta (1l) | 1 | C D S | 8.000 | 0 | 8.000 | Minorista | 5.200 | 5.200 | 2.800 | Malbec / Catena Zapata / Los Aromos | — |
| 19 | 14 | 16/11 | DV Catena Cab.-Malbec (750) | 25 | C D S | 20.000 | **25.000** | 475.000 | **Mayorista** | 13.000 | 325.000 | 150.000 | Blend / Catena Zapata / Viñedos del Valle | — |
| 21 | 16 | 16/11 | A. Zapata Cabernet (750ml) | 1 | C D S | 14.000 | 0 | 14.000 | Minorista | 9.100 | 9.100 | 4.900 | Cabernet S. / Catena Zapata / Los Aromos | — |
| 24 | 19 | 25/11 | A. Zapata Malbec Alta (1l) | 1 | C D S | 8.000 | 0 | 8.000 | Minorista | 5.200 | 5.200 | 2.800 | Malbec / Catena Zapata / Los Aromos | — |
| 25 | 19 | 25/11 | A. Zapata Chardonnay (1l) | 1 | C D S | 30.000 | 0 | 30.000 | Minorista | 19.500 | 19.500 | 10.500 | Chardonnay / Catena Zapata / Viñedos del Valle | — |
| 27 | 21 | 25/11 | A. Zapata Chardonnay (1l) | 1 | C D S | 30.000 | 0 | 30.000 | Minorista | 19.500 | 19.500 | 10.500 | Chardonnay / Catena Zapata / Viñedos del Valle | — |
| 28 | 22 | 26/11 | Zuccardi Serie A Torrontés (2L) | 1 | C D S | 3.500 | 0 | 3.500 | Minorista | 2.275 | 2.275 | 1.225 | Torrontés / Zuccardi / Alto Horizonte | — |
| 29 | 23 | 02/12 | A. Zapata Chardonnay (750ml) | 2 | C S | 21.000 | 21.000 | 21.000 | 2x1 | 13.650 | 27.300 | **−6.300** | Chardonnay / Catena Zapata / Viñedos del Valle | — |
| 30 | 23 | 02/12 | A. Zapata Malbec Alta (1l) | 1 | C S | 8.000 | 5.000 | 3.000 | $5.000 menos | 5.200 | 5.200 | **−2.200** | Malbec / Catena Zapata / Los Aromos | — |
| 31 | 23 | 02/12 | DV Catena Cab.-Malbec (750) | 1 | C S | 20.000 | 4.000 | 16.000 | 20 % | 13.000 | 13.000 | 3.000 | Blend / Catena Zapata / Viñedos del Valle | Black Friday |
| 32 | 24 | 07/12 | Zuccardi Q Chardonnay (750ml) | 2 | C S | 15.000 | 15.000 | 15.000 | 2x1 | 9.750 | 19.500 | **−4.500** | Chardonnay / Zuccardi / Tierra Noble | — |
| 33 | 25 | 07/12 | Taymente Cabernet (750ml) | 1 | S | 52.000 | 10.400 | 41.600 | 20 % | 33.800 (se conserva) | 33.800 | 7.800 | Cabernet S. / Huarpe / Viñedos del Valle | Black Friday |

### Criterios

- **Costo:** promedio actual de la variante. En las líneas 5 y 7 es $8.906,25, que incluye una compra del 07/12,
  posterior a esas ventas.
- **Desglose:** en 14 líneas lo cobrado es igual al precio minorista actual; en las líneas 7 y 19, al mayorista con la
  cantidad mínima superada. No hay historial de precios, así que la coincidencia exacta es la evidencia disponible. No
  había promociones en esas fechas.
- **Nombres:** las 21 líneas pasan al nombre actual del catálogo ("Rutini", "ZUMUVA" y "Alto vino" se reemplazan).
- **Pedidos:** se completan `items_original_total` y `promotions_discount_total` de los 12 pedidos sin desglose, para
  que coincidan con sus líneas. En el detalle de los pedidos 4 y 14 aparecerá el descuento mayorista.
- **Campaña:** solo líneas 31 y 33 (promoción de Black Friday, dentro de la vigencia).
- **Fechas:** no cambia ninguna (las 15 usan `payments.created_at`). `approved_at_source` pasa de
  `RECOVERED_FROM_CREATED_AT` a `RECORDED`, y el backend deja de tratarlas como aproximadas.

## 4. Vinecol Malbec

Variante sin ventas en esos 21 registros. Costo inicial $26.000 (65 %), compra de 20 unidades a $28.000 y promedio
$27.142,86. Su origen es `MIXED`, y la regla de estadísticas lo clasifica según el **origen inicial**: estimado.

Solución: cambiar `initial_cost_source` a `DECLARED`. Pasa a "Informado" sin tocar promedio, compra ni stock. Es la misma
regla para Zuccardi Q Cabernet 750ml. En las 35 variantes sin compras se cambia además `cost_source`. La captura de
inventario del 08/12 se reetiqueta igual. **Ningún valor de costo cambia, solo su origen.**

## 5. Resultado esperado (todas las ventas)

| Indicador | Hoy | Después |
|---|--:|--:|
| Ventas | 15 | 15 |
| Facturación | $1.066.100 | $1.066.100 |
| Ticket promedio | $71.073,33 | $71.073,33 |
| Descuentos | $55.400 | **$110.400** |
| Costo de mercadería vendida | $33.800 (1 línea) | **$781.912,50** |
| Ganancia comercial | $7.800 (1 línea) | **$284.187,50** |
| Margen comercial | 18,75 % (1 línea) | **26,66 %** |

| Mes | Ventas | Facturación | Descuentos | Costo | Ganancia |
|---|--:|--:|--:|--:|--:|
| Junio | 2 | 335.000 | 30.000 | 254.437,50 | 80.562,50 |
| Noviembre | 10 | 634.500 | 25.000 | 428.675 | 205.825 |
| Diciembre | 3 | 96.600 | 55.400 | 98.800 | **−2.200** |

| Categoría | Ventas | Ganancia | Margen |
|---|--:|--:|--:|
| Blend | 491.000 | 153.000 | 31,2 % |
| Cabernet Sauvignon | 390.600 | 93.262,50 | 23,9 % |
| Chardonnay | 117.000 | 17.550 | 15,0 % |
| Malbec | 39.000 | 10.400 | 26,7 % |
| Torrontés | 28.500 | 9.975 | 35,0 % |

| Proveedor | Ventas | Ganancia | Margen |
|---|--:|--:|--:|
| Viñedos del Valle | 969.600 | 263.412,50 | 27,2 % |
| Bodega Los Aromos | 53.000 | 15.300 | 28,9 % |
| Bodega Alto Horizonte | 28.500 | 9.975 | 35,0 % |
| Bodega Tierra Noble | 15.000 | −4.500 | −30,0 % |

| Producto | Ventas | Ganancia | Margen |
|---|--:|--:|--:|
| DV Catena Cabernet-Malbec | 491.000 | 153.000 | 31,2 % |
| Zuccardi Q Cabernet Sauvignon | 335.000 | 80.562,50 | 24,0 % |
| Angélica Zapata Chardonnay | 102.000 | 22.050 | 21,6 % |
| Zuccardi Serie A Torrontés | 28.500 | 9.975 | 35,0 % |
| Taymente Cabernet Sauvignon | 41.600 | 7.800 | 18,8 % |
| Angélica Zapata Malbec Alta | 27.000 | 6.200 | 23,0 % |
| Angélica Zapata Cabernet Sauvignon | 14.000 | 4.900 | 35,0 % |
| Rutini Encuentro Malbec | 12.000 | 4.200 | 35,0 % |
| Zuccardi Q Chardonnay | 15.000 | −4.500 | −30,0 % |

| Promoción | Ventas | Descuento | Ganancia | Margen |
|---|--:|--:|--:|--:|
| 2x1 chardonay | 36.000 | 36.000 | −10.800 | −30,0 % |
| $5.000 menos | 3.000 | 5.000 | −2.200 | −73,3 % |
| 20 % en artículos seleccionados | 57.600 | 14.400 | 10.800 | 18,8 % |

Las tres promociones quedan completas. Inventario activo: $51.769.700, todo "Informado" (36 variantes, 7.839 unidades).
Las cifras del total, del mes actual, de producto, categoría, proveedor, promociones e inventario se comprobaron con el
backend levantado contra la copia regularizada.

Con la regularización aplicada, el backend informa 0 ventas con fecha aproximada, 0 líneas sin desglose, nada sin
clasificar y todos los costos como "Informado".

**Pendiente en el frontend** (al aplicar): quitar el recuadro "Cómo leer estas cifras" (salvo la aclaración de que la
ganancia comercial no es ganancia neta), y no mostrar los orígenes de costo sin datos en tarjetas, leyendas e inventario.

## 6. Backup, ejecución, validación y rollback

1. Detener el backend.
2. Backup completo en `vinoteca/backups-db/` (fuera de Git) y comprobar que restaura en un contenedor aislado.
3. Ejecutar `V13_01` con `mysql --default-character-set=utf8mb4`, sin `--force`. Es una sola transacción: si los datos
   cambiaron desde la auditoría o falla un control, no queda nada aplicado. No se puede ejecutar dos veces.
4. Comparar con `INFORME_VALORES.md` y los totales de la sección 5.
5. Iniciar el backend y revisar los dos paneles.
6. Si algo falla: `V13_90`. Como último recurso, restaurar el dump.

## 7. Prueba en la copia aislada

| Verificación | Resultado |
|---|---|
| Importes cobrados de los 15 pedidos y pagos | Sin cambios |
| Facturación | $1.066.100, igual |
| Descuentos | $110.400; en cada línea, lista × cantidad − descuento = neto |
| Costo histórico | 21 de 21 líneas |
| Categoría, marca y proveedor | 21 de 21 líneas |
| Stock, precios y valores de costo | Sin cambios |
| Movimientos de stock | Mismo contenido (tabla sin cambios) |
| Tablas | 32 antes y después; solo cambian las 5 previstas |
| Estadísticas (backend contra la copia) | Coinciden con la sección 5 |
| Segunda ejecución | Rechazada, sin cambios |
| Control final forzado a fallar | Nada aplicado |
| Rollback | Las 32 tablas quedan con la misma suma de control que al inicio |

El backend de la prueba se ejecutó con el `.jar` de la última compilación, credenciales ficticias y tareas programadas
desactivadas.

## 8. Ejecución sobre `corralon_db` (08/12/2026)

- Backend detenido; sin conexiones abiertas a la base.
- Backup: `vinoteca/backups-db/corralon_db-antes-v134-20261208-172621.sql` (con su `.sha256`). Restaurado en un
  contenedor aislado: las 32 tablas con la misma suma de control que la base real. Sobre esa copia se ensayaron
  `V13_01` y `V13_90`.
- `V13_01` aplicado. Cambiaron `order_items`, `orders`, `payments`, `product_variants` e `inventory_snapshots`;
  esquema idéntico; valores iguales a los del ensayo.
- 21 líneas: facturación $1.066.100, descuentos $110.400, costo $781.912,50, ninguna sin costo ni snapshot.
- 15 pagos: $1.066.100, fechas iguales a la creación del pago y marcadas como registradas.
- Stock 7.897 unidades y 84 movimientos, sin cambios.
- Estadísticas comprobadas con el backend real: ganancia comercial $284.187,50 (26,66 %).
- Rollback disponible: `V13_90__rollback.sql`, y como último recurso el backup.

