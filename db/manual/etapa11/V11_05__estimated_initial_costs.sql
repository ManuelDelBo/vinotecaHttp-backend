-- ============================================================================
-- Etapa 11 - Costos de compra y costo promedio ponderado
-- Archivo : V11_05__estimated_initial_costs.sql
-- Tipo    : DATOS. Costo inicial automatico = 65 % del precio de lista actual, SOLO para las variantes que ya existian al
--           aplicar la V11 (initial_cost_eligible = 1) y no tienen costo. Escribe unicamente columnas de costo: no cambia stock
--           ni precios y no crea movimientos. Es una sola sentencia (atomica) e idempotente: repetirla no cambia nada.
--           La fecha se guarda en hora de Argentina; sin usuario, porque la carga es automatica.
-- ============================================================================

SET NAMES utf8mb4;

UPDATE product_variants
   SET average_cost        = ROUND(price * 0.65, 2),
       cost_source         = 'ESTIMATED_INITIAL_COST',
       initial_cost        = ROUND(price * 0.65, 2),
       initial_cost_source = 'ESTIMATED_INITIAL_COST',
       cost_initialized_at = UTC_TIMESTAMP(6) - INTERVAL 3 HOUR
 WHERE initial_cost_eligible = b'1'
   AND average_cost IS NULL;

SELECT ROW_COUNT() AS variantes_estimadas;
