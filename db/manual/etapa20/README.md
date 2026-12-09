# Etapa 20 - Mercado Pago Checkout Pro (Orders API)

Estado: **pendiente. No se aplico en `corralon_db`.** Requiere V19.

El backend con este codigo **no arranca sin V20** (`ddl-auto=validate`), aunque Mercado Pago este apagado.

Orden, con el backend detenido y un backup hecho: `V20_00`, `V20_01`, `V20_99` y recien entonces iniciar.

Rollback: volver al backend anterior y ejecutar `V20_90` (con registros, antes `SET @confirmar_borrado = 'SI';`).
