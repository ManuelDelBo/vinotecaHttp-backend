-- ============================================================================
-- Etapa 5 - Transferencia del carrito de invitado (idempotencia)
-- Archivo : V5_90__rollback.sql
-- Tipo    : DDL de reversa. NO ejecutar salvo que haga falta volver atras.
--
-- Descarta la tabla cart_transfers. Solo se pierde el historial de idempotencia (que
-- transferencias ya se aplicaron): ningun carrito, usuario, pedido ni otro dato cambia.
-- Antes de revertir, desplegar la version de la aplicacion SIN esta funcion: la actual no
-- arranca sin la tabla (ddl-auto=validate).
-- ============================================================================

DROP TABLE cart_transfers;
