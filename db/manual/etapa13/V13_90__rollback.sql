-- =====================================================================================================================
-- V13.4 - Rollback de V13_01: restaura los valores anteriores (auditados el 2026-12-08), columna por columna.
-- No crea tablas. Una sola transaccion. Ejecutar con el cliente mysql sin --force y con el backend detenido.
-- =====================================================================================================================
SET NAMES utf8mb4;
START TRANSACTION;

-- order_items
UPDATE order_items SET original_unit_price=NULL, discount_amount=NULL, price_source=NULL, unit_cost=NULL, unit_cost_source=NULL, product_name_snapshot=NULL, variant_attribute_snapshot=NULL, snapshot_recorded_at=NULL, product_id_snapshot=NULL, category_id_snapshot=NULL, category_name_snapshot=NULL, brand_id_snapshot=NULL, brand_name_snapshot=NULL, supplier_id_snapshot=NULL, supplier_name_snapshot=NULL, campaign_id_snapshot=NULL, campaign_name_snapshot=NULL WHERE id=5;
UPDATE order_items SET original_unit_price=NULL, discount_amount=NULL, price_source=NULL, unit_cost=NULL, unit_cost_source=NULL, product_name_snapshot=NULL, variant_attribute_snapshot=NULL, snapshot_recorded_at=NULL, product_id_snapshot=NULL, category_id_snapshot=NULL, category_name_snapshot=NULL, brand_id_snapshot=NULL, brand_name_snapshot=NULL, supplier_id_snapshot=NULL, supplier_name_snapshot=NULL, campaign_id_snapshot=NULL, campaign_name_snapshot=NULL WHERE id=6;
UPDATE order_items SET original_unit_price=NULL, discount_amount=NULL, price_source=NULL, unit_cost=NULL, unit_cost_source=NULL, product_name_snapshot=NULL, variant_attribute_snapshot=NULL, snapshot_recorded_at=NULL, product_id_snapshot=NULL, category_id_snapshot=NULL, category_name_snapshot=NULL, brand_id_snapshot=NULL, brand_name_snapshot=NULL, supplier_id_snapshot=NULL, supplier_name_snapshot=NULL, campaign_id_snapshot=NULL, campaign_name_snapshot=NULL WHERE id=7;
UPDATE order_items SET original_unit_price=NULL, discount_amount=NULL, price_source=NULL, unit_cost=NULL, unit_cost_source=NULL, product_name_snapshot=NULL, variant_attribute_snapshot=NULL, snapshot_recorded_at=NULL, product_id_snapshot=NULL, category_id_snapshot=NULL, category_name_snapshot=NULL, brand_id_snapshot=NULL, brand_name_snapshot=NULL, supplier_id_snapshot=NULL, supplier_name_snapshot=NULL, campaign_id_snapshot=NULL, campaign_name_snapshot=NULL WHERE id=8;
UPDATE order_items SET original_unit_price=NULL, discount_amount=NULL, price_source=NULL, unit_cost=NULL, unit_cost_source=NULL, product_name_snapshot='Rutini', variant_attribute_snapshot='750ml', snapshot_recorded_at=NULL, product_id_snapshot=NULL, category_id_snapshot=NULL, category_name_snapshot=NULL, brand_id_snapshot=NULL, brand_name_snapshot=NULL, supplier_id_snapshot=NULL, supplier_name_snapshot=NULL, campaign_id_snapshot=NULL, campaign_name_snapshot=NULL WHERE id=9;
UPDATE order_items SET original_unit_price=NULL, discount_amount=NULL, price_source=NULL, unit_cost=NULL, unit_cost_source=NULL, product_name_snapshot='ZUMUVA', variant_attribute_snapshot='2L', snapshot_recorded_at=NULL, product_id_snapshot=NULL, category_id_snapshot=NULL, category_name_snapshot=NULL, brand_id_snapshot=NULL, brand_name_snapshot=NULL, supplier_id_snapshot=NULL, supplier_name_snapshot=NULL, campaign_id_snapshot=NULL, campaign_name_snapshot=NULL WHERE id=10;
UPDATE order_items SET original_unit_price=NULL, discount_amount=NULL, price_source=NULL, unit_cost=NULL, unit_cost_source=NULL, product_name_snapshot='Alto vino', variant_attribute_snapshot='1l', snapshot_recorded_at=NULL, product_id_snapshot=NULL, category_id_snapshot=NULL, category_name_snapshot=NULL, brand_id_snapshot=NULL, brand_name_snapshot=NULL, supplier_id_snapshot=NULL, supplier_name_snapshot=NULL, campaign_id_snapshot=NULL, campaign_name_snapshot=NULL WHERE id=11;
UPDATE order_items SET original_unit_price=NULL, discount_amount=NULL, price_source=NULL, unit_cost=NULL, unit_cost_source=NULL, product_name_snapshot='ZUMUVA', variant_attribute_snapshot='1L', snapshot_recorded_at=NULL, product_id_snapshot=NULL, category_id_snapshot=NULL, category_name_snapshot=NULL, brand_id_snapshot=NULL, brand_name_snapshot=NULL, supplier_id_snapshot=NULL, supplier_name_snapshot=NULL, campaign_id_snapshot=NULL, campaign_name_snapshot=NULL WHERE id=13;
UPDATE order_items SET original_unit_price=NULL, discount_amount=NULL, price_source=NULL, unit_cost=NULL, unit_cost_source=NULL, product_name_snapshot='Angélica Zapata Chardonnay', variant_attribute_snapshot='750ml', snapshot_recorded_at=NULL, product_id_snapshot=NULL, category_id_snapshot=NULL, category_name_snapshot=NULL, brand_id_snapshot=NULL, brand_name_snapshot=NULL, supplier_id_snapshot=NULL, supplier_name_snapshot=NULL, campaign_id_snapshot=NULL, campaign_name_snapshot=NULL WHERE id=17;
UPDATE order_items SET original_unit_price=NULL, discount_amount=NULL, price_source=NULL, unit_cost=NULL, unit_cost_source=NULL, product_name_snapshot='Angélica Zapata Malbec Alta', variant_attribute_snapshot='1l', snapshot_recorded_at=NULL, product_id_snapshot=NULL, category_id_snapshot=NULL, category_name_snapshot=NULL, brand_id_snapshot=NULL, brand_name_snapshot=NULL, supplier_id_snapshot=NULL, supplier_name_snapshot=NULL, campaign_id_snapshot=NULL, campaign_name_snapshot=NULL WHERE id=18;
UPDATE order_items SET original_unit_price=NULL, discount_amount=NULL, price_source=NULL, unit_cost=NULL, unit_cost_source=NULL, product_name_snapshot='DV Catena Cabernet-Malbec', variant_attribute_snapshot='750', snapshot_recorded_at=NULL, product_id_snapshot=NULL, category_id_snapshot=NULL, category_name_snapshot=NULL, brand_id_snapshot=NULL, brand_name_snapshot=NULL, supplier_id_snapshot=NULL, supplier_name_snapshot=NULL, campaign_id_snapshot=NULL, campaign_name_snapshot=NULL WHERE id=19;
UPDATE order_items SET original_unit_price=NULL, discount_amount=NULL, price_source=NULL, unit_cost=NULL, unit_cost_source=NULL, product_name_snapshot='Angélica Zapata Cabernet Sauvignon', variant_attribute_snapshot='750ml', snapshot_recorded_at=NULL, product_id_snapshot=NULL, category_id_snapshot=NULL, category_name_snapshot=NULL, brand_id_snapshot=NULL, brand_name_snapshot=NULL, supplier_id_snapshot=NULL, supplier_name_snapshot=NULL, campaign_id_snapshot=NULL, campaign_name_snapshot=NULL WHERE id=21;
UPDATE order_items SET original_unit_price=NULL, discount_amount=NULL, price_source=NULL, unit_cost=NULL, unit_cost_source=NULL, product_name_snapshot='Angélica Zapata Malbec Alta', variant_attribute_snapshot='1l', snapshot_recorded_at=NULL, product_id_snapshot=NULL, category_id_snapshot=NULL, category_name_snapshot=NULL, brand_id_snapshot=NULL, brand_name_snapshot=NULL, supplier_id_snapshot=NULL, supplier_name_snapshot=NULL, campaign_id_snapshot=NULL, campaign_name_snapshot=NULL WHERE id=24;
UPDATE order_items SET original_unit_price=NULL, discount_amount=NULL, price_source=NULL, unit_cost=NULL, unit_cost_source=NULL, product_name_snapshot='Angélica Zapata Chardonnay', variant_attribute_snapshot='1l', snapshot_recorded_at=NULL, product_id_snapshot=NULL, category_id_snapshot=NULL, category_name_snapshot=NULL, brand_id_snapshot=NULL, brand_name_snapshot=NULL, supplier_id_snapshot=NULL, supplier_name_snapshot=NULL, campaign_id_snapshot=NULL, campaign_name_snapshot=NULL WHERE id=25;
UPDATE order_items SET original_unit_price=NULL, discount_amount=NULL, price_source=NULL, unit_cost=NULL, unit_cost_source=NULL, product_name_snapshot='Angélica Zapata Chardonnay', variant_attribute_snapshot='1l', snapshot_recorded_at=NULL, product_id_snapshot=NULL, category_id_snapshot=NULL, category_name_snapshot=NULL, brand_id_snapshot=NULL, brand_name_snapshot=NULL, supplier_id_snapshot=NULL, supplier_name_snapshot=NULL, campaign_id_snapshot=NULL, campaign_name_snapshot=NULL WHERE id=27;
UPDATE order_items SET original_unit_price=NULL, discount_amount=NULL, price_source=NULL, unit_cost=NULL, unit_cost_source=NULL, product_name_snapshot='Zuccardi Serie A Torrontés', variant_attribute_snapshot='2L', snapshot_recorded_at=NULL, product_id_snapshot=NULL, category_id_snapshot=NULL, category_name_snapshot=NULL, brand_id_snapshot=NULL, brand_name_snapshot=NULL, supplier_id_snapshot=NULL, supplier_name_snapshot=NULL, campaign_id_snapshot=NULL, campaign_name_snapshot=NULL WHERE id=28;
UPDATE order_items SET original_unit_price=21000.00, discount_amount=21000.00, price_source='PROMOTION', unit_cost=NULL, unit_cost_source=NULL, product_name_snapshot='Angélica Zapata Chardonnay', variant_attribute_snapshot='750ml', snapshot_recorded_at=NULL, product_id_snapshot=NULL, category_id_snapshot=NULL, category_name_snapshot=NULL, brand_id_snapshot=NULL, brand_name_snapshot=NULL, supplier_id_snapshot=NULL, supplier_name_snapshot=NULL, campaign_id_snapshot=NULL, campaign_name_snapshot=NULL WHERE id=29;
UPDATE order_items SET original_unit_price=8000.00, discount_amount=5000.00, price_source='PROMOTION', unit_cost=NULL, unit_cost_source=NULL, product_name_snapshot='Angélica Zapata Malbec Alta', variant_attribute_snapshot='1l', snapshot_recorded_at=NULL, product_id_snapshot=NULL, category_id_snapshot=NULL, category_name_snapshot=NULL, brand_id_snapshot=NULL, brand_name_snapshot=NULL, supplier_id_snapshot=NULL, supplier_name_snapshot=NULL, campaign_id_snapshot=NULL, campaign_name_snapshot=NULL WHERE id=30;
UPDATE order_items SET original_unit_price=20000.00, discount_amount=4000.00, price_source='PROMOTION', unit_cost=NULL, unit_cost_source=NULL, product_name_snapshot='DV Catena Cabernet-Malbec', variant_attribute_snapshot='750', snapshot_recorded_at=NULL, product_id_snapshot=NULL, category_id_snapshot=NULL, category_name_snapshot=NULL, brand_id_snapshot=NULL, brand_name_snapshot=NULL, supplier_id_snapshot=NULL, supplier_name_snapshot=NULL, campaign_id_snapshot=NULL, campaign_name_snapshot=NULL WHERE id=31;
UPDATE order_items SET original_unit_price=15000.00, discount_amount=15000.00, price_source='PROMOTION', unit_cost=NULL, unit_cost_source=NULL, product_name_snapshot='Zuccardi Q Chardonnay', variant_attribute_snapshot='750ml', snapshot_recorded_at=NULL, product_id_snapshot=NULL, category_id_snapshot=NULL, category_name_snapshot=NULL, brand_id_snapshot=NULL, brand_name_snapshot=NULL, supplier_id_snapshot=NULL, supplier_name_snapshot=NULL, campaign_id_snapshot=NULL, campaign_name_snapshot=NULL WHERE id=32;
UPDATE order_items SET original_unit_price=52000.00, discount_amount=10400.00, price_source='PROMOTION', unit_cost=33800.0000, unit_cost_source='ESTIMATED_INITIAL_COST', product_name_snapshot='Taymente Cabernet Sauvignon', variant_attribute_snapshot='750ml', snapshot_recorded_at=NULL, product_id_snapshot=NULL, category_id_snapshot=NULL, category_name_snapshot=NULL, brand_id_snapshot=NULL, brand_name_snapshot=NULL, supplier_id_snapshot=NULL, supplier_name_snapshot=NULL, campaign_id_snapshot=NULL, campaign_name_snapshot=NULL WHERE id=33;

-- orders
UPDATE orders SET items_original_total=NULL, promotions_discount_total=NULL WHERE id=3;
UPDATE orders SET items_original_total=NULL, promotions_discount_total=NULL WHERE id=4;
UPDATE orders SET items_original_total=NULL, promotions_discount_total=NULL WHERE id=5;
UPDATE orders SET items_original_total=NULL, promotions_discount_total=NULL WHERE id=6;
UPDATE orders SET items_original_total=NULL, promotions_discount_total=NULL WHERE id=8;
UPDATE orders SET items_original_total=NULL, promotions_discount_total=NULL WHERE id=12;
UPDATE orders SET items_original_total=NULL, promotions_discount_total=NULL WHERE id=13;
UPDATE orders SET items_original_total=NULL, promotions_discount_total=NULL WHERE id=14;
UPDATE orders SET items_original_total=NULL, promotions_discount_total=NULL WHERE id=16;
UPDATE orders SET items_original_total=NULL, promotions_discount_total=NULL WHERE id=19;
UPDATE orders SET items_original_total=NULL, promotions_discount_total=NULL WHERE id=21;
UPDATE orders SET items_original_total=NULL, promotions_discount_total=NULL WHERE id=22;

-- payments
UPDATE payments SET approved_at_source='RECOVERED_FROM_CREATED_AT' WHERE id=1;
UPDATE payments SET approved_at_source='RECOVERED_FROM_CREATED_AT' WHERE id=2;
UPDATE payments SET approved_at_source='RECOVERED_FROM_CREATED_AT' WHERE id=3;
UPDATE payments SET approved_at_source='RECOVERED_FROM_CREATED_AT' WHERE id=4;
UPDATE payments SET approved_at_source='RECOVERED_FROM_CREATED_AT' WHERE id=5;
UPDATE payments SET approved_at_source='RECOVERED_FROM_CREATED_AT' WHERE id=8;
UPDATE payments SET approved_at_source='RECOVERED_FROM_CREATED_AT' WHERE id=9;
UPDATE payments SET approved_at_source='RECOVERED_FROM_CREATED_AT' WHERE id=10;
UPDATE payments SET approved_at_source='RECOVERED_FROM_CREATED_AT' WHERE id=11;
UPDATE payments SET approved_at_source='RECOVERED_FROM_CREATED_AT' WHERE id=12;
UPDATE payments SET approved_at_source='RECOVERED_FROM_CREATED_AT' WHERE id=13;
UPDATE payments SET approved_at_source='RECOVERED_FROM_CREATED_AT' WHERE id=14;
UPDATE payments SET approved_at_source='RECOVERED_FROM_CREATED_AT' WHERE id=15;
UPDATE payments SET approved_at_source='RECOVERED_FROM_CREATED_AT' WHERE id=16;
UPDATE payments SET approved_at_source='RECOVERED_FROM_CREATED_AT' WHERE id=17;

-- product_variants: la etiqueta del promedio vuelve solo si sigue como la dejo la regularizacion (sin compras posteriores)
UPDATE product_variants SET initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=1;
UPDATE product_variants SET cost_source=IF(cost_source='DECLARED','ESTIMATED_INITIAL_COST',cost_source), initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=2;
UPDATE product_variants SET cost_source=IF(cost_source='DECLARED','ESTIMATED_INITIAL_COST',cost_source), initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=3;
UPDATE product_variants SET cost_source=IF(cost_source='DECLARED','ESTIMATED_INITIAL_COST',cost_source), initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=4;
UPDATE product_variants SET cost_source=IF(cost_source='DECLARED','ESTIMATED_INITIAL_COST',cost_source), initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=5;
UPDATE product_variants SET cost_source=IF(cost_source='DECLARED','ESTIMATED_INITIAL_COST',cost_source), initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=6;
UPDATE product_variants SET cost_source=IF(cost_source='DECLARED','ESTIMATED_INITIAL_COST',cost_source), initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=7;
UPDATE product_variants SET cost_source=IF(cost_source='DECLARED','ESTIMATED_INITIAL_COST',cost_source), initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=8;
UPDATE product_variants SET cost_source=IF(cost_source='DECLARED','ESTIMATED_INITIAL_COST',cost_source), initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=9;
UPDATE product_variants SET cost_source=IF(cost_source='DECLARED','ESTIMATED_INITIAL_COST',cost_source), initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=10;
UPDATE product_variants SET cost_source=IF(cost_source='DECLARED','ESTIMATED_INITIAL_COST',cost_source), initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=20;
UPDATE product_variants SET cost_source=IF(cost_source='DECLARED','ESTIMATED_INITIAL_COST',cost_source), initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=21;
UPDATE product_variants SET cost_source=IF(cost_source='DECLARED','ESTIMATED_INITIAL_COST',cost_source), initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=22;
UPDATE product_variants SET cost_source=IF(cost_source='DECLARED','ESTIMATED_INITIAL_COST',cost_source), initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=23;
UPDATE product_variants SET cost_source=IF(cost_source='DECLARED','ESTIMATED_INITIAL_COST',cost_source), initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=24;
UPDATE product_variants SET cost_source=IF(cost_source='DECLARED','ESTIMATED_INITIAL_COST',cost_source), initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=25;
UPDATE product_variants SET cost_source=IF(cost_source='DECLARED','ESTIMATED_INITIAL_COST',cost_source), initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=26;
UPDATE product_variants SET cost_source=IF(cost_source='DECLARED','ESTIMATED_INITIAL_COST',cost_source), initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=27;
UPDATE product_variants SET cost_source=IF(cost_source='DECLARED','ESTIMATED_INITIAL_COST',cost_source), initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=28;
UPDATE product_variants SET cost_source=IF(cost_source='DECLARED','ESTIMATED_INITIAL_COST',cost_source), initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=29;
UPDATE product_variants SET cost_source=IF(cost_source='DECLARED','ESTIMATED_INITIAL_COST',cost_source), initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=30;
UPDATE product_variants SET cost_source=IF(cost_source='DECLARED','ESTIMATED_INITIAL_COST',cost_source), initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=31;
UPDATE product_variants SET cost_source=IF(cost_source='DECLARED','ESTIMATED_INITIAL_COST',cost_source), initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=32;
UPDATE product_variants SET cost_source=IF(cost_source='DECLARED','ESTIMATED_INITIAL_COST',cost_source), initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=33;
UPDATE product_variants SET cost_source=IF(cost_source='DECLARED','ESTIMATED_INITIAL_COST',cost_source), initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=34;
UPDATE product_variants SET cost_source=IF(cost_source='DECLARED','ESTIMATED_INITIAL_COST',cost_source), initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=35;
UPDATE product_variants SET initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=36;
UPDATE product_variants SET cost_source=IF(cost_source='DECLARED','ESTIMATED_INITIAL_COST',cost_source), initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=37;
UPDATE product_variants SET cost_source=IF(cost_source='DECLARED','ESTIMATED_INITIAL_COST',cost_source), initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=38;
UPDATE product_variants SET cost_source=IF(cost_source='DECLARED','ESTIMATED_INITIAL_COST',cost_source), initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=39;
UPDATE product_variants SET cost_source=IF(cost_source='DECLARED','ESTIMATED_INITIAL_COST',cost_source), initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=40;
UPDATE product_variants SET cost_source=IF(cost_source='DECLARED','ESTIMATED_INITIAL_COST',cost_source), initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=41;
UPDATE product_variants SET cost_source=IF(cost_source='DECLARED','ESTIMATED_INITIAL_COST',cost_source), initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=42;
UPDATE product_variants SET cost_source=IF(cost_source='DECLARED','ESTIMATED_INITIAL_COST',cost_source), initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=43;
UPDATE product_variants SET cost_source=IF(cost_source='DECLARED','ESTIMATED_INITIAL_COST',cost_source), initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=44;
UPDATE product_variants SET cost_source=IF(cost_source='DECLARED','ESTIMATED_INITIAL_COST',cost_source), initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=45;
UPDATE product_variants SET cost_source=IF(cost_source='DECLARED','ESTIMATED_INITIAL_COST',cost_source), initial_cost_source='ESTIMATED_INITIAL_COST' WHERE id=46;

-- inventory_snapshots
UPDATE inventory_snapshots SET cost_source='ESTIMATED_INITIAL_COST' WHERE id IN (2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23,24,25,26,28,29,30,31,32,33,34,35,36,37);

COMMIT;

SELECT 'Rollback aplicado' AS resultado;
