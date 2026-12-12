# Etapa 20 - Mercado Pago Checkout Pro (Orders API)

Estado: **pendiente. No se aplico en `corralon_db`.** Requiere V19.

El backend con este codigo **no arranca sin V20** (`ddl-auto=validate`), aunque Mercado Pago este apagado.

Orden, con el backend detenido y un backup hecho: `V20_00`, `V20_01`, `V20_99` y recien entonces iniciar.

Rollback: volver al backend anterior y ejecutar `V20_90` (con registros, antes `SET @confirmar_borrado = 'SI';`).

> **Actualización 2026-12-11** (documentación, no se modificó ningún script): en solo lectura se comprobó que las tablas `mp_orders`, `mp_transactions`, `mp_adjustments` y `mp_webhook_events` **existen** en `corralon_db` y que el backend actual arranca contra ella. El estado «pendiente» de arriba es el de la fecha en que se escribió este archivo; la fecha de aplicación no está registrada.
