# Etapa 19 - Avisos internos para clientes

Estado: **aplicada en `corralon_db` el 2026-12-08** (backup `corralon_db_pre-V19-20261208-231203.sql`). Requiere V17 y V18.

Orden, con el backend detenido y un backup hecho: `V19_00`, `V19_01`, `V19_99` y recien entonces iniciar el backend
nuevo (sin V19 no arranca: `ddl-auto=validate`). No se generan avisos de eventos anteriores.

Rollback: volver al backend anterior y ejecutar `V19_90` (no borra avisos sin `SET @confirmar_borrado = 'SI';`).
