# Etapa 14 - Pagos reales, Etapa 0 (scripts SQL manuales)

Estado: **aplicada en la base de desarrollo `corralon_db` el 08/12/2026** (`V14_01` sin errores; no se ejecuto `V14_90`).

Backup previo `corralon_db_pre-V14-20261208-190216.sql` y `.sha256` (restaurado de prueba: 32 tablas identicas) y
registros en `v14-registros-20261208-190216`, ambos en `backups-db`. Tras arrancar el backend solo cambiaron
`permit_entity` (96 a 97) y `role_permits` (197 a 200).

Solo agrega `PAYMENT_CONFIRM` al ENUM de permisos. No cambia pedidos, pagos ni stock.

| Orden | Archivo | Efecto |
|---|---|---|
| 0 | `V14_00__prevalidacion.sql` | Solo lectura |
| 1 | `V14_01__payment_confirm_permit.sql` | Agrega el valor al ENUM |
| 2 | `V14_99__postvalidacion.sql` | Solo lectura |
| — | `V14_90__rollback.sql` | Reversa |

## Orden de despliegue

El backend nuevo **no arranca sin `V14_01`**: al iniciar intenta guardar `PAYMENT_CONFIRM` y la columna lo rechaza.

1. Detener el backend.
2. Backup logico completo y verificado, fuera de los repositorios (ver `../etapa12/README.md`).
3. `V14_00`, `V14_01` y `V14_99`.
4. Iniciar el backend nuevo y ejecutar otra vez `V14_99`.
5. Cerrar sesion y volver a entrar (los permisos viajan en el token).
