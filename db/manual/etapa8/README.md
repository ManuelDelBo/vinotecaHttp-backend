# Etapa 8 - Correo simple al publicar una campaña (scripts SQL manuales)

Estado: **propuesta verificada solo en bases descartables. NO ejecutada en la base de desarrollo.** Aplicarla allí requiere autorización explícita y un backup verificado.

## Archivos

| Orden | Archivo | Tipo | Efecto |
|---|---|---|---|
| 0 | `V8_00__prevalidacion.sql` | Solo lectura | Estado de la V8, que la V7 esté aplicada, **si hay datos que la V8 eliminaría (BLOQUEO)**, conteo exacto de todas las tablas, huellas de 14 tablas y de la estructura (sin lo que cambia la V8). Su salida desde la sección 2 es idéntica antes y después de `V8_01` y tras `V8_90` |
| 1 | `V8_01__campaign_email_on_publish.sql` | DDL sobre `campaigns` | Agrega `send_email_on_publish`; elimina `last_email_sent_at`, `last_email_recipients` y `chk_campaigns_email`. No modifica ninguna fila |
| 2 | `V8_99__postvalidacion.sql` | Solo lectura | Confirma la columna nueva, la ausencia de las viejas y de la restricción, y que ninguna campaña quedó con la casilla marcada. `FALTANTE` o `ERROR` = problema |
| — | `V8_90__rollback.sql` | DDL de reversa | Quita la casilla y restaura las dos columnas (vacías) y la restricción, en su posición original |

Requiere la V7 aplicada.

## Qué cambia

- **Se agrega** `campaigns.send_email_on_publish BIT(1) NOT NULL DEFAULT 0`: la casilla «Enviar email al publicar la campaña». Las campañas existentes quedan en 0 (sin correo): ninguna cambia de comportamiento.
- **Se elimina** el registro del último envío del correo manual (`last_email_sent_at`, `last_email_recipients`) y su restricción `chk_campaigns_email`. El correo manual (audiencia, confirmación, reenvío y seguimiento) se reemplazó por un correo simple al publicar, que no guarda nada.

## Protección contra pérdida de datos

Si alguna campaña tiene un envío registrado en las columnas que se eliminan, `V8_00` informa `BLOQUEO` y `V8_01` **se detiene con un error antes de tocar nada** (hay que revisar esos datos primero). Por eso el rollback restaura las columnas vacías sin perder nada.

## Orden de despliegue

1. Backup lógico completo y verificado.
2. `V8_00` (sin `BLOQUEO`), `V8_01` y `V8_99` (sin `FALTANTE` ni `ERROR`).
3. Recién entonces, iniciar la versión de la aplicación que usa la casilla (arranca con `ddl-auto=validate`).

Rollback: desplegar antes la versión anterior de la aplicación y luego `V8_90`; si también se revierte la V7, `V8_90` va primero.
