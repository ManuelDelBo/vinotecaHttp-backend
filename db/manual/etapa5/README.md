# Etapa 5 - Transferencia del carrito de invitado (scripts SQL manuales)

Estado: **propuesta verificada solo en una base descartable. NO ejecutada en la base de desarrollo.** Aplicarla allí requiere autorización explícita y un backup verificado.

## Archivos

| Orden | Archivo | Tipo | Efecto |
|---|---|---|---|
| 1 | `V5_01__cart_transfers.sql` | DDL aditivo | Crea la tabla `cart_transfers` (una fila por transferencia aplicada). No modifica ninguna tabla ni dato existente |
| 2 | `V5_99__postvalidacion.sql` | Solo lectura | Confirma tabla, columnas, clave única `(user_id, transfer_id)` y clave foránea con `ON DELETE CASCADE`. Filas con `FALTANTE` o `ERROR` = problema |
| — | `V5_90__rollback.sql` | DDL de reversa | `DROP TABLE cart_transfers`. Solo se pierde el historial de idempotencia |

Requiere `etapa2`, `etapa3` y `etapa4` ya aplicadas.

## Orden de despliegue

1. Backup lógico completo y verificado.
2. `V5_01` y luego `V5_99` (sin `FALTANTE` ni `ERROR`).
3. Recién entonces, desplegar la versión de la aplicación que usa el carrito de invitado: arranca con `ddl-auto=validate` y no inicia sin la tabla.
