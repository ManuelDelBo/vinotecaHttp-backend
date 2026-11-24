# Etapa 3 - Verificación de correo electrónico (scripts SQL manuales)

Estado: **propuesta verificada solo en una base descartable. NO ejecutada en la base de desarrollo.** Aplicarla allí requiere autorización explícita y un backup verificado.

## Archivos

| Orden | Archivo | Tipo | Efecto |
|---|---|---|---|
| 1 | `V3_01__email_verification.sql` | DDL + backfill | `users.email_verified_at`; los usuarios existentes quedan verificados; tabla `email_verification_tokens` (solo el hash SHA-256 del token) |
| 2 | `V3_99__postvalidacion.sql` | Solo lectura | Confirma columna, tabla, índices, clave foránea y que no quedó ningún usuario sin verificar. Filas con `FALTANTE` o `ERROR` = problema |
| — | `V3_90__rollback.sql` | DDL de reversa | Borra la tabla y la columna. **No recupera datos.** |

Requiere los scripts de [`../etapa2`](../etapa2/README.md) ya aplicados.

## Orden de despliegue

1. Backup lógico completo y verificado.
2. `V3_01` y luego `V3_99` (sin `FALTANTE` ni `ERROR`).
3. Recién entonces, desplegar la versión de la aplicación que usa la verificación: arranca con `ddl-auto=validate` y no inicia sin estos objetos.
4. Antes de desplegar, el correo (`MAIL_ENABLED=true`, Brevo) tiene que estar funcionando: sin correo, nadie nuevo puede activar su cuenta.

## Qué se verificó (base descartable, 2026-11)

`scripts/verify-schema.ps1` aplica la línea base reconstruida, `etapa2` y `etapa3`, y comprueba:

1. Con `etapa2` solamente, `ddl-auto=validate` **falla** con las entidades actuales (control negativo: falta `etapa3`).
2. Con `etapa3` aplicada, `validate` pasa y `V3_99` no informa faltantes ni errores (incluido el backfill sobre los datos de ejemplo).
3. El rollback `V3_90` hace que `validate` vuelva a fallar, y reaplicar lo deja bien.

## Decisiones de diseño

- `email_verified_at` nulo = cuenta pendiente (sin sesión); no se reutiliza `credentials.enabled`, que significa «deshabilitada por un administrador».
- Los tokens se guardan hasheados; se conservan al usarse o invalidarse (`used_at`) para contar los envíos de la última hora.
- `email` del token: si coincide con `users.email` verifica el registro; si no, confirma un cambio de correo.
