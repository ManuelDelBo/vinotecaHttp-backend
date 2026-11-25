# Etapa 4 - Fecha de nacimiento y mayoría de edad (scripts SQL manuales)

Estado: **propuesta verificada solo en una base descartable. NO ejecutada en la base de desarrollo.** Aplicarla allí requiere autorización explícita y un backup verificado.

## Archivos

| Orden | Archivo | Tipo | Efecto |
|---|---|---|---|
| 1 | `V4_01__birth_date.sql` | DDL + backfill | Agrega `users.birth_date DATE`, asigna a **todos los usuarios existentes la misma fecha ficticia** (hoy menos 18 años, calculada al ejecutar) y la deja `NOT NULL`. No modifica ninguna otra columna |
| 2 | `V4_99__postvalidacion.sql` | Solo lectura | Confirma columna `DATE NOT NULL`, ningún usuario sin fecha ni menor de 18 años. Filas con `FALTANTE` o `ERROR` = problema |
| — | `V4_90__rollback.sql` | DDL de reversa | Borra la columna. **No recupera las fechas.** |

Requiere [`../etapa2`](../etapa2/README.md) y [`../etapa3`](../etapa3/README.md) ya aplicados.

## Qué hace con los usuarios existentes

- Todos reciben **la misma fecha**: `DATE_SUB(CURDATE(), INTERVAL 18 YEAR)` en el momento de ejecutar el script (zona horaria del servidor MySQL). Quedan con exactamente 18 años ese día, así que cumplen la regla de mayoría de edad.
- Es una fecha **ficticia**: sirve porque los datos actuales son ficticios. Con datos reales no habría que usar esta migración.
- La columna se crea primero permitiendo nulos, se completa y recién entonces pasa a `NOT NULL`. Los registros nuevos ingresan su propia fecha.
- Los usuarios existentes siguen ingresando y usando todo igual: el login, la verificación y los permisos no consultan la fecha de nacimiento.

## Orden de despliegue

1. Backup lógico completo y verificado.
2. `V4_01` **completo y en una sola sesión** (usa una variable de sesión), y luego `V4_99` (sin `FALTANTE` ni `ERROR`).
3. Recién entonces, desplegar la versión de la aplicación que usa `birth_date`: arranca con `ddl-auto=validate` y no inicia sin la columna.
4. Con la aplicación en marcha, `V4_99` sigue sirviendo mientras no haya usuarios menores de 18 años (el registro no los admite).

## Qué se verificó (base descartable)

`scripts/verify-schema.ps1` aplica la línea base reconstruida, `etapa2`, `etapa3` y `etapa4`, y comprueba:

1. Sin `etapa4`, `ddl-auto=validate` **falla** con las entidades actuales (control negativo: falta `birth_date`).
2. Con `etapa4` aplicada, `validate` pasa y `V4_99` no informa faltantes ni errores.
3. **El resto de las columnas de `users` no cambia** (huella de todas las demás columnas antes y después) y todos los usuarios comparten la misma fecha ficticia.
4. El rollback `V4_90` hace que `validate` vuelva a fallar, y reaplicar lo deja bien.
