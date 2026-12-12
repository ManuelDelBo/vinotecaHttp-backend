# Imágenes en Cloudinary

**Cloudinary es el único almacenamiento de imágenes.** La carpeta `uploads/`, la ruta `/uploads/**` y el proveedor local se retiraron.

Solo el backend habla con Cloudinary. Angular recibe URLs y no tiene ninguna credencial.

## Configuración

| Variable | Uso | Valor por defecto |
|---|---|---|
| `CLOUDINARY_CLOUD_NAME`, `CLOUDINARY_API_KEY`, `CLOUDINARY_API_SECRET` | Credenciales (solo en `.env`, nunca en Git) | **obligatorias** |
| `CLOUDINARY_FOLDER` | Carpeta raíz (`vinoteca-dev` en desarrollo) | `vinoteca` |
| `CLOUDINARY_TIMEOUT_SECONDS` | Tiempo máximo de cada llamada | `30` |
| `PENDING_DELETION_RETRY_ENABLED` | Reintento automático de eliminaciones pendientes | `true` |

Si falta alguna credencial, la aplicación **no arranca** y el aviso de arranque nombra las que faltan. No hay almacenamiento alternativo. `IMAGE_STORAGE_PROVIDER` ya no se usa: si quedó en un `.env`, se ignora.

Requiere la etapa 9 de la base (`db/manual/etapa9/`): la aplicación arranca con `ddl-auto=validate`. Una base anterior a la migración debe además pasar por `scripts/migrate-images.ps1`: las filas sin `secure_url` no muestran imagen.

## Dónde está cada imagen

| Caso | `image_path` / `cover_image_path` | `public_id` | URL publicada |
|---|---|---|---|
| Subida desde la aplicación | igual a `public_id` | `<carpeta>/products/<uuid>` | `secure_url` |
| Migrada desde `uploads/` | ruta del archivo original (solo informativa) | `<carpeta>/products/<id>-<huella>` | `secure_url` |

Las campañas usan `cover_public_id` y `cover_secure_url`, con carpeta `<carpeta>/campaigns/`. En las imágenes de producto, `url` es la dirección a mostrar; `imagePath` es un dato interno. Eliminar una imagen o una portada borra el recurso de Cloudinary. Productos y campañas no se borran: se desactivan y conservan sus imágenes.

Cada base independiente debe usar su propio `CLOUDINARY_FOLDER`: si dos comparten recursos, un borrado en una afecta a la otra.

## Outbox: qué se registra y cuándo

La tabla `cloudinary_pending_deletions` funciona como outbox. Una fila **abierta** (`completed_at` nulo) significa «este recurso hay que eliminarlo, salvo que algo lo use».

| Momento | Escritura | Transacción |
|---|---|---|
| Antes de subir | se abre la fila del `public_id` (`UPLOAD_COMPENSATION_FAILED`) | propia, confirmada antes de llamar a Cloudinary |
| Al guardar la referencia | se cierra esa fila (`completed_at`, `last_error = 'ENLAZADO…'`) | **la misma** que guarda la imagen |
| Al quitar o reemplazar una referencia | se abre la fila del recurso viejo (`DELETE_FAILED`) | **la misma** que cambia la referencia |
| Después del commit | se reserva la fila, se elimina el recurso y se cierra | escrituras cortas, fuera de la transacción de negocio |

Consecuencias:

- No puede confirmarse el cambio de una referencia sin que quede registrado el borrado. Si el registro falla, el cambio se deshace.
- Si el proceso muere después del commit, el reintento hace el borrado.
- Si una subida funciona y la base falla, se intenta borrar enseguida; si el proceso muere antes, la fila sigue abierta y el reintento la toma pasados 15 minutos.
- Si el reintento ya tomó una subida, la transacción que iba a guardarla se rechaza (`502`): nunca queda una referencia a un recurso eliminado.
- Una subida que falla (por ejemplo, por tiempo de espera) no se borra en el momento, porque Cloudinary podría terminar de crearla: queda para el reintento.
- Antes de borrar siempre se comprueba que ningún producto ni campaña use el recurso.

Los motivos conservan los nombres que admite la base (V9_02): `UPLOAD_COMPENSATION_FAILED` es «subida sin referencia» y `DELETE_FAILED` es «borrado pendiente», aunque todavía no haya fallado nada. Una fila cerrada significa «no queda nada por hacer»: recurso eliminado, o enlazado y en uso.

## Concurrencia

- Las portadas se reemplazan y quitan con la fila de la campaña bloqueada (`SELECT … FOR UPDATE`): cada reemplazo ve como anterior la portada que realmente está guardada.
- Altas, bajas y cambio de principal de imágenes bloquean el producto: se respetan el máximo de 5, el mínimo de 1 y una sola principal.
- Las subidas se hacen fuera de la transacción; el bloqueo dura solo el guardado.
- `CampaignEntity` y `ProductImageEntity` usan `@DynamicUpdate`: editar el nombre de una campaña leída antes de un reemplazo no restaura la portada vieja.

## Errores

- **Falla una subida de un lote, o la base:** no se guarda nada y se eliminan las subidas de la operación. Cloudinary caído responde `502`.
- **Se eliminó o reemplazó una imagen y Cloudinary falla:** el cambio queda confirmado, la respuesta es correcta y la fila queda abierta.

### Reintentos

Cada 15 minutos se procesan hasta 10 filas abiertas, en un **hilo propio** (`cloudinary-pending-retry`): una llamada lenta no demora el vencimiento de pedidos ni las demás tareas programadas, y no se solapan dos pasadas. El intento inmediato cuenta como el primero; cada fallo duplica la espera (5, 10, 20 minutos… hasta 24 horas) y tras 10 intentos la fila queda abierta para revisión manual.

- Antes de llamar a Cloudinary se reserva la fila con una actualización condicional: dos procesos no toman el mismo pendiente.
- Un recurso en uso **no se elimina**; queda anotado en `last_error`.
- Las filas nunca se borran.
- Si fallan tres seguidos, la pasada se corta hasta la siguiente.
- En `last_error` solo se guardan textos propios y el nombre de la excepción, nunca credenciales.
- Configuración en `app.storage.pending-retry`: `upload-grace-minutes` (15, mínimo 5), `min-delay-minutes`, `max-attempts`, `batch-size`, `interval-ms`.

El reintento es parte de la garantía: con `PENDING_DELETION_RETRY_ENABLED=false` las filas se registran igual pero no se procesan.

Consultas útiles:

```sql
-- Sin completar
SELECT id, public_id, reason, attempts, created_at, last_attempt_at, last_error
  FROM cloudinary_pending_deletions WHERE completed_at IS NULL ORDER BY created_at;

-- Volver a intentar uno que agotó los intentos
UPDATE cloudinary_pending_deletions SET attempts = 0, last_attempt_at = NULL WHERE id = ? AND completed_at IS NULL;
```

Si se resuelve a mano desde el panel de Cloudinary, el siguiente reintento recibe «not found» y completa la fila.

## Respaldo y recuperación

La base guarda solo referencias: **respaldar la base no respalda las imágenes.** Un respaldo completo es el dump más una descarga de cada `secure_url`. El respaldo de la migración está en `..\backups-db\` (dump, `cloudinary-…\` con las imágenes nombradas por `public_id` y sus `.sha256`); no se actualiza solo.

| Situación | Cómo se recupera |
|---|---|
| Se perdió un recurso en Cloudinary | volver a subir el archivo del respaldo **con el mismo `public_id`** desde la consola de Cloudinary y comprobar con `verify`. La URL guardada incluye una versión: si no responde, actualizar `secure_url` (con backup previo) |
| Hacen falta los archivos de la antigua `uploads/` | `git checkout d5aebb3 -- uploads` (último commit que la contiene antes de esta integración) o la copia de `backups-db` |
| Se perdió la base | restaurar el dump |

No hay una herramienta que restaure en bloque desde la descarga de Cloudinary.

## Herramienta de migración y verificación

`scripts/migrate-images.ps1` es un programa aparte: sin servidor web ni tareas programadas. Usa la base y las credenciales del `.env`, con Java 21 o superior en `JAVA_HOME`.

```powershell
.\scripts\migrate-images.ps1 -Mode verify
```

Comprueba que cada `secure_url` guardada responda (`VERIFIED` o `VERIFY_FAILED`). Es el control recomendado de forma periódica.

Los modos `dry-run` y `execute` migran filas **sin** `public_id` a partir de archivos (`-UploadDir`, por defecto `uploads`). Hoy no hay filas así; sirven si se restaura una base anterior a la migración junto con su copia de `uploads/`. `execute` exige `-Confirm MIGRAR` y exactamente uno de `-Limit N` o `-All`; sube con un identificador determinista sin sobrescribir, verifica la URL antes de guardar y es seguro repetirlo. La primera prueba está documentada en [prueba-migracion-cloudinary.md](historico/prueba-migracion-cloudinary.md) (histórico).

## Limitaciones conocidas

- **Subida que termina muy tarde:** si Cloudinary creara un recurso más de 15 minutos después de pedido, y el reintento ya lo hubiera dado por inexistente, quedaría sin registro. Las llamadas tienen un tiempo máximo de 30 segundos.
- **Intentos agotados:** tras 10 fallos, la fila espera revisión manual. No hay aviso automático.
- **Crecimiento:** hay una fila por cada recurso subido y no se purgan.
- **Alta de un vino en dos pasos:** si Cloudinary falla al subir las fotos, el producto queda creado sin ellas.

## Pruebas

Ninguna prueba llama a Cloudinary: usan un almacenamiento falso o el SDK simulado, y las de integración usan credenciales ficticias aunque el `.env` tenga las reales. `ImageOutboxIntegrationTest` cubre interrupciones, fallos de commit y operaciones simultáneas contra MySQL real. Ver `docs/pruebas-integracion.md`; el esquema se verifica con `scripts/verify-schema.ps1`.
