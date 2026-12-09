# Etapa 15 - Datos de cobro por transferencia (scripts SQL manuales)

Estado: **aplicada en la base de desarrollo `corralon_db` el 08/12/2026** (no se ejecuto `V15_90`).

Backup previo `corralon_db_pre-V15-20261208-200515.sql` y `.sha256` (restaurado de prueba: 32 tablas identicas) y
registros en `v15-registros-20261208-200515`, ambos en `backups-db`. Las 32 tablas previas quedaron identicas.

| Orden | Archivo | Efecto |
|---|---|---|
| 0 | `V15_00__prevalidacion.sql` | Solo lectura |
| 1 | `V15_01__transfer_settings.sql` | Tabla `transfer_settings` y columnas `transfer_*` en `payments` |
| 2 | `V15_99__postvalidacion.sql` | Solo lectura |
| — | `V15_90__rollback.sql` | Reversa destructiva (protegida si hay datos) |

## Orden de despliegue

El backend nuevo **no arranca sin `V15_01`** (`ddl-auto=validate`).

1. Detener el backend.
2. Backup logico completo y verificado, fuera de los repositorios (ver `../etapa12/README.md`).
3. `V15_00`, `V15_01` y `V15_99`.
4. Iniciar el backend nuevo.
5. Como administrador, cargar los datos en Gestion interna > Datos de cobro por transferencia. Hasta entonces la
   transferencia esta deshabilitada.
