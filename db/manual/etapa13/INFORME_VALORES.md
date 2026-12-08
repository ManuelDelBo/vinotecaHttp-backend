# V13.4 — Valores anteriores y posteriores

Aplicado sobre corralon_db el 08/12/2026 (valores verificados iguales a los del ensayo). Solo figuran las columnas que cambian, como `anterior → posterior`;
`∅` es NULL. Además, en `order_items` se completan `product_id_snapshot`, `category_id_snapshot`, `brand_id_snapshot`,
`supplier_id_snapshot`, `campaign_id_snapshot` y `snapshot_recorded_at` (todos antes ∅).

## order_items — 21 filas cambian de 21 revisadas

| id | original_unit_price | discount_amount | price_source | unit_cost | unit_cost_source | product_name_snapshot | variant_attribute_snapshot | category_name_snapshot | brand_name_snapshot | supplier_name_snapshot | campaign_name_snapshot |
|--:|---|---|---|---|---|---|---|---|---|---|---|
| 5 | ∅ → 12500.00 | ∅ → 0.00 | ∅ → RETAIL | ∅ → 8906.2500 | ∅ → MIXED | ∅ → Zuccardi Q Cabernet Sauvignon | ∅ → 750ml | ∅ → Cabernet Sauvignon | ∅ → Zuccardi | ∅ → Viñedos del Valle | sin cambio |
| 6 | ∅ → 15000.00 | ∅ → 0.00 | ∅ → RETAIL | ∅ → 9750.0000 | ∅ → DECLARED | ∅ → Zuccardi Q Cabernet Sauvignon | ∅ → 1l | ∅ → Cabernet Sauvignon | ∅ → Zuccardi | ∅ → Viñedos del Valle | sin cambio |
| 7 | ∅ → 12500.00 | ∅ → 30000.00 | ∅ → WHOLESALE | ∅ → 8906.2500 | ∅ → MIXED | ∅ → Zuccardi Q Cabernet Sauvignon | ∅ → 750ml | ∅ → Cabernet Sauvignon | ∅ → Zuccardi | ∅ → Viñedos del Valle | sin cambio |
| 8 | ∅ → 15000.00 | ∅ → 0.00 | ∅ → RETAIL | ∅ → 9750.0000 | ∅ → DECLARED | ∅ → Zuccardi Q Cabernet Sauvignon | ∅ → 1l | ∅ → Cabernet Sauvignon | ∅ → Zuccardi | ∅ → Viñedos del Valle | sin cambio |
| 9 | ∅ → 12000.00 | ∅ → 0.00 | ∅ → RETAIL | ∅ → 7800.0000 | ∅ → DECLARED | Rutini → Rutini Encuentro Malbec | sin cambio | ∅ → Malbec | ∅ → Rutini | ∅ → Bodega Los Aromos | sin cambio |
| 10 | ∅ → 3500.00 | ∅ → 0.00 | ∅ → RETAIL | ∅ → 2275.0000 | ∅ → DECLARED | ZUMUVA → Zuccardi Serie A Torrontés | sin cambio | ∅ → Torrontés | ∅ → Zuccardi | ∅ → Bodega Alto Horizonte | sin cambio |
| 11 | ∅ → 8000.00 | ∅ → 0.00 | ∅ → RETAIL | ∅ → 5200.0000 | ∅ → DECLARED | Alto vino → Angélica Zapata Malbec Alta | sin cambio | ∅ → Malbec | ∅ → Catena Zapata | ∅ → Bodega Los Aromos | sin cambio |
| 13 | ∅ → 2000.00 | ∅ → 0.00 | ∅ → RETAIL | ∅ → 1300.0000 | ∅ → DECLARED | ZUMUVA → Zuccardi Serie A Torrontés | sin cambio | ∅ → Torrontés | ∅ → Zuccardi | ∅ → Bodega Alto Horizonte | sin cambio |
| 17 | ∅ → 21000.00 | ∅ → 0.00 | ∅ → RETAIL | ∅ → 13650.0000 | ∅ → DECLARED | sin cambio | sin cambio | ∅ → Chardonnay | ∅ → Catena Zapata | ∅ → Viñedos del Valle | sin cambio |
| 18 | ∅ → 8000.00 | ∅ → 0.00 | ∅ → RETAIL | ∅ → 5200.0000 | ∅ → DECLARED | sin cambio | sin cambio | ∅ → Malbec | ∅ → Catena Zapata | ∅ → Bodega Los Aromos | sin cambio |
| 19 | ∅ → 20000.00 | ∅ → 25000.00 | ∅ → WHOLESALE | ∅ → 13000.0000 | ∅ → DECLARED | sin cambio | sin cambio | ∅ → Blend | ∅ → Catena Zapata | ∅ → Viñedos del Valle | sin cambio |
| 21 | ∅ → 14000.00 | ∅ → 0.00 | ∅ → RETAIL | ∅ → 9100.0000 | ∅ → DECLARED | sin cambio | sin cambio | ∅ → Cabernet Sauvignon | ∅ → Catena Zapata | ∅ → Bodega Los Aromos | sin cambio |
| 24 | ∅ → 8000.00 | ∅ → 0.00 | ∅ → RETAIL | ∅ → 5200.0000 | ∅ → DECLARED | sin cambio | sin cambio | ∅ → Malbec | ∅ → Catena Zapata | ∅ → Bodega Los Aromos | sin cambio |
| 25 | ∅ → 30000.00 | ∅ → 0.00 | ∅ → RETAIL | ∅ → 19500.0000 | ∅ → DECLARED | sin cambio | sin cambio | ∅ → Chardonnay | ∅ → Catena Zapata | ∅ → Viñedos del Valle | sin cambio |
| 27 | ∅ → 30000.00 | ∅ → 0.00 | ∅ → RETAIL | ∅ → 19500.0000 | ∅ → DECLARED | sin cambio | sin cambio | ∅ → Chardonnay | ∅ → Catena Zapata | ∅ → Viñedos del Valle | sin cambio |
| 28 | ∅ → 3500.00 | ∅ → 0.00 | ∅ → RETAIL | ∅ → 2275.0000 | ∅ → DECLARED | sin cambio | sin cambio | ∅ → Torrontés | ∅ → Zuccardi | ∅ → Bodega Alto Horizonte | sin cambio |
| 29 | sin cambio | sin cambio | sin cambio | ∅ → 13650.0000 | ∅ → DECLARED | sin cambio | sin cambio | ∅ → Chardonnay | ∅ → Catena Zapata | ∅ → Viñedos del Valle | sin cambio |
| 30 | sin cambio | sin cambio | sin cambio | ∅ → 5200.0000 | ∅ → DECLARED | sin cambio | sin cambio | ∅ → Malbec | ∅ → Catena Zapata | ∅ → Bodega Los Aromos | sin cambio |
| 31 | sin cambio | sin cambio | sin cambio | ∅ → 13000.0000 | ∅ → DECLARED | sin cambio | sin cambio | ∅ → Blend | ∅ → Catena Zapata | ∅ → Viñedos del Valle | ∅ → Black Friday |
| 32 | sin cambio | sin cambio | sin cambio | ∅ → 9750.0000 | ∅ → DECLARED | sin cambio | sin cambio | ∅ → Chardonnay | ∅ → Zuccardi | ∅ → Bodega Tierra Noble | sin cambio |
| 33 | sin cambio | sin cambio | sin cambio | sin cambio | ESTIMATED_INITIAL_COST → DECLARED | sin cambio | sin cambio | ∅ → Cabernet Sauvignon | ∅ → Huarpe | ∅ → Viñedos del Valle | ∅ → Black Friday |

## orders — 12 filas cambian de 15 revisadas

| id | items_original_total | promotions_discount_total |
|--:|---|---|
| 3 | ∅ → 70000.00 | ∅ → 0.00 |
| 4 | ∅ → 295000.00 | ∅ → 30000.00 |
| 5 | ∅ → 33000.00 | ∅ → 0.00 |
| 6 | ∅ → 8000.00 | ∅ → 0.00 |
| 8 | ∅ → 4000.00 | ∅ → 0.00 |
| 12 | ∅ → 21000.00 | ∅ → 0.00 |
| 13 | ∅ → 8000.00 | ∅ → 0.00 |
| 14 | ∅ → 500000.00 | ∅ → 25000.00 |
| 16 | ∅ → 14000.00 | ∅ → 0.00 |
| 19 | ∅ → 38000.00 | ∅ → 0.00 |
| 21 | ∅ → 30000.00 | ∅ → 0.00 |
| 22 | ∅ → 3500.00 | ∅ → 0.00 |

## payments — 15 filas cambian de 15 revisadas

| id | approved_at_source |
|--:|---|
| 1 | RECOVERED_FROM_CREATED_AT → RECORDED |
| 2 | RECOVERED_FROM_CREATED_AT → RECORDED |
| 3 | RECOVERED_FROM_CREATED_AT → RECORDED |
| 4 | RECOVERED_FROM_CREATED_AT → RECORDED |
| 5 | RECOVERED_FROM_CREATED_AT → RECORDED |
| 8 | RECOVERED_FROM_CREATED_AT → RECORDED |
| 9 | RECOVERED_FROM_CREATED_AT → RECORDED |
| 10 | RECOVERED_FROM_CREATED_AT → RECORDED |
| 11 | RECOVERED_FROM_CREATED_AT → RECORDED |
| 12 | RECOVERED_FROM_CREATED_AT → RECORDED |
| 13 | RECOVERED_FROM_CREATED_AT → RECORDED |
| 14 | RECOVERED_FROM_CREATED_AT → RECORDED |
| 15 | RECOVERED_FROM_CREATED_AT → RECORDED |
| 16 | RECOVERED_FROM_CREATED_AT → RECORDED |
| 17 | RECOVERED_FROM_CREATED_AT → RECORDED |

## product_variants — 37 filas cambian de 38 revisadas

| id | initial_cost_source | cost_source |
|--:|---|---|
| 1 | ESTIMATED_INITIAL_COST → DECLARED | sin cambio |
| 2 | ESTIMATED_INITIAL_COST → DECLARED | ESTIMATED_INITIAL_COST → DECLARED |
| 3 | ESTIMATED_INITIAL_COST → DECLARED | ESTIMATED_INITIAL_COST → DECLARED |
| 4 | ESTIMATED_INITIAL_COST → DECLARED | ESTIMATED_INITIAL_COST → DECLARED |
| 5 | ESTIMATED_INITIAL_COST → DECLARED | ESTIMATED_INITIAL_COST → DECLARED |
| 6 | ESTIMATED_INITIAL_COST → DECLARED | ESTIMATED_INITIAL_COST → DECLARED |
| 7 | ESTIMATED_INITIAL_COST → DECLARED | ESTIMATED_INITIAL_COST → DECLARED |
| 8 | ESTIMATED_INITIAL_COST → DECLARED | ESTIMATED_INITIAL_COST → DECLARED |
| 9 | ESTIMATED_INITIAL_COST → DECLARED | ESTIMATED_INITIAL_COST → DECLARED |
| 10 | ESTIMATED_INITIAL_COST → DECLARED | ESTIMATED_INITIAL_COST → DECLARED |
| 20 | ESTIMATED_INITIAL_COST → DECLARED | ESTIMATED_INITIAL_COST → DECLARED |
| 21 | ESTIMATED_INITIAL_COST → DECLARED | ESTIMATED_INITIAL_COST → DECLARED |
| 22 | ESTIMATED_INITIAL_COST → DECLARED | ESTIMATED_INITIAL_COST → DECLARED |
| 23 | ESTIMATED_INITIAL_COST → DECLARED | ESTIMATED_INITIAL_COST → DECLARED |
| 24 | ESTIMATED_INITIAL_COST → DECLARED | ESTIMATED_INITIAL_COST → DECLARED |
| 25 | ESTIMATED_INITIAL_COST → DECLARED | ESTIMATED_INITIAL_COST → DECLARED |
| 26 | ESTIMATED_INITIAL_COST → DECLARED | ESTIMATED_INITIAL_COST → DECLARED |
| 27 | ESTIMATED_INITIAL_COST → DECLARED | ESTIMATED_INITIAL_COST → DECLARED |
| 28 | ESTIMATED_INITIAL_COST → DECLARED | ESTIMATED_INITIAL_COST → DECLARED |
| 29 | ESTIMATED_INITIAL_COST → DECLARED | ESTIMATED_INITIAL_COST → DECLARED |
| 30 | ESTIMATED_INITIAL_COST → DECLARED | ESTIMATED_INITIAL_COST → DECLARED |
| 31 | ESTIMATED_INITIAL_COST → DECLARED | ESTIMATED_INITIAL_COST → DECLARED |
| 32 | ESTIMATED_INITIAL_COST → DECLARED | ESTIMATED_INITIAL_COST → DECLARED |
| 33 | ESTIMATED_INITIAL_COST → DECLARED | ESTIMATED_INITIAL_COST → DECLARED |
| 34 | ESTIMATED_INITIAL_COST → DECLARED | ESTIMATED_INITIAL_COST → DECLARED |
| 35 | ESTIMATED_INITIAL_COST → DECLARED | ESTIMATED_INITIAL_COST → DECLARED |
| 36 | ESTIMATED_INITIAL_COST → DECLARED | sin cambio |
| 37 | ESTIMATED_INITIAL_COST → DECLARED | ESTIMATED_INITIAL_COST → DECLARED |
| 38 | ESTIMATED_INITIAL_COST → DECLARED | ESTIMATED_INITIAL_COST → DECLARED |
| 39 | ESTIMATED_INITIAL_COST → DECLARED | ESTIMATED_INITIAL_COST → DECLARED |
| 40 | ESTIMATED_INITIAL_COST → DECLARED | ESTIMATED_INITIAL_COST → DECLARED |
| 41 | ESTIMATED_INITIAL_COST → DECLARED | ESTIMATED_INITIAL_COST → DECLARED |
| 42 | ESTIMATED_INITIAL_COST → DECLARED | ESTIMATED_INITIAL_COST → DECLARED |
| 43 | ESTIMATED_INITIAL_COST → DECLARED | ESTIMATED_INITIAL_COST → DECLARED |
| 44 | ESTIMATED_INITIAL_COST → DECLARED | ESTIMATED_INITIAL_COST → DECLARED |
| 45 | ESTIMATED_INITIAL_COST → DECLARED | ESTIMATED_INITIAL_COST → DECLARED |
| 46 | ESTIMATED_INITIAL_COST → DECLARED | ESTIMATED_INITIAL_COST → DECLARED |

## inventory_snapshots — 35 filas cambian de 38 revisadas

| id | cost_source |
|--:|---|
| 2 | ESTIMATED_INITIAL_COST → DECLARED |
| 3 | ESTIMATED_INITIAL_COST → DECLARED |
| 4 | ESTIMATED_INITIAL_COST → DECLARED |
| 5 | ESTIMATED_INITIAL_COST → DECLARED |
| 6 | ESTIMATED_INITIAL_COST → DECLARED |
| 7 | ESTIMATED_INITIAL_COST → DECLARED |
| 8 | ESTIMATED_INITIAL_COST → DECLARED |
| 9 | ESTIMATED_INITIAL_COST → DECLARED |
| 10 | ESTIMATED_INITIAL_COST → DECLARED |
| 11 | ESTIMATED_INITIAL_COST → DECLARED |
| 12 | ESTIMATED_INITIAL_COST → DECLARED |
| 13 | ESTIMATED_INITIAL_COST → DECLARED |
| 14 | ESTIMATED_INITIAL_COST → DECLARED |
| 15 | ESTIMATED_INITIAL_COST → DECLARED |
| 16 | ESTIMATED_INITIAL_COST → DECLARED |
| 17 | ESTIMATED_INITIAL_COST → DECLARED |
| 18 | ESTIMATED_INITIAL_COST → DECLARED |
| 19 | ESTIMATED_INITIAL_COST → DECLARED |
| 20 | ESTIMATED_INITIAL_COST → DECLARED |
| 21 | ESTIMATED_INITIAL_COST → DECLARED |
| 22 | ESTIMATED_INITIAL_COST → DECLARED |
| 23 | ESTIMATED_INITIAL_COST → DECLARED |
| 24 | ESTIMATED_INITIAL_COST → DECLARED |
| 25 | ESTIMATED_INITIAL_COST → DECLARED |
| 26 | ESTIMATED_INITIAL_COST → DECLARED |
| 28 | ESTIMATED_INITIAL_COST → DECLARED |
| 29 | ESTIMATED_INITIAL_COST → DECLARED |
| 30 | ESTIMATED_INITIAL_COST → DECLARED |
| 31 | ESTIMATED_INITIAL_COST → DECLARED |
| 32 | ESTIMATED_INITIAL_COST → DECLARED |
| 33 | ESTIMATED_INITIAL_COST → DECLARED |
| 34 | ESTIMATED_INITIAL_COST → DECLARED |
| 35 | ESTIMATED_INITIAL_COST → DECLARED |
| 36 | ESTIMATED_INITIAL_COST → DECLARED |
| 37 | ESTIMATED_INITIAL_COST → DECLARED |
