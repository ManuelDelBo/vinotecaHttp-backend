# Etapa 9 - Imágenes en Cloudinary (scripts SQL manuales)

Estado: **V9_01 y V9_02 aplicadas en la base de desarrollo (`corralon_db`) el 2026-12-03**, con backup verificado, ensayo previo en un contenedor descartable, postvalidaciones en OK y datos originales idénticos. Las reversas no se ejecutaron. Cualquier otra base necesita la misma secuencia. Uso de la integración: `docs/imagenes-cloudinary.md`.

La etapa tiene **dos scripts de cambio independientes**, cada uno con su postvalidación y su reversa:

| Orden | Archivo | Tipo | Efecto |
|---|---|---|---|
| 0 | `V9_00__prevalidacion.sql` | Solo lectura | Versión de MySQL (CHECK efectivos desde 8.0.16), que la V8 esté aplicada, tipos de `image_path` y `cover_image_path`, que los nombres nuevos estén libres, estado de V9_01 y V9_02 y conteos. Filas `BLOQUEO` impiden aplicar |
| 1 | `V9_01__cloudinary_columns.sql` | DDL aditivo | 4 columnas **NULL** (`product_images.public_id`, `secure_url`; `campaigns.cover_public_id`, `cover_secure_url`) y 2 índices únicos. No modifica ninguna fila ni las columnas actuales |
| 1b | `V9_01_99__postvalidacion_columnas.sql` | Solo lectura | Valida V9_01. `FALTANTE` o `ERROR` = problema |
| 2 | `V9_02__cloudinary_pending_deletions.sql` | DDL aditivo | Tabla `cloudinary_pending_deletions` (eliminaciones fallidas y compensaciones de subida fallidas, para reintentar). Independiente de V9_01 |
| 2b | `V9_02_99__postvalidacion_pendientes.sql` | Solo lectura | Valida V9_02 |
| — | `V9_01_90__rollback_columnas.sql` | **Reversa destructiva (manual)** | Informe de lo que se perdería; el `DROP` está **comentado** |
| — | `V9_02_90__rollback_pendientes.sql` | **Reversa destructiva (manual)** | Informe de lo que se perdería; el `DROP` está **comentado** |

## Las reversas NO son inocuas

**Desde que se retiró el almacenamiento local, la reversión de V9_01 no es utilizable:** la aplicación solo muestra imágenes que tengan `secure_url`.

Como están entregadas, ejecutar un `*_90__rollback_*` completo **no elimina nada**: solo informa. Para revertir hay que decidirlo y quitar los comentarios a mano.

- **Revertir V9_01 elimina `public_id` y `secure_url`**, la única referencia a los recursos ya subidos a Cloudinary. Esos recursos quedan huérfanos en la nube y las imágenes subidas después de la V9 (que no tienen archivo en `uploads/`) dejan de mostrarse.
- **Revertir V9_02 elimina los pendientes registrados**: cada fila sin completar es un recurso que sigue en Cloudinary y que la aplicación ya no podrá reintentar borrar.

## Decisiones de diseño

- **Colación binaria** (`utf8mb4_bin`) en los identificadores públicos: Cloudinary distingue mayúsculas de minúsculas y la colación por defecto de las tablas (`utf8mb4_0900_ai_ci`) no, lo que haría chocar identificadores distintos en el índice único.
- **Índices únicos** sobre los identificadores: admiten varios `NULL`; 255 × 4 bytes = 1020 bytes (límite de clave InnoDB: 3072).
- **Fechas** de la tabla de pendientes: las calcula la aplicación (hora de Argentina), sin `CURRENT_TIMESTAMP` de MySQL.
- `V9_02` tiene columnas `NOT NULL` porque es una tabla nueva; las columnas agregadas a tablas existentes (V9_01) sí admiten `NULL`.

## Criterio de `image_path`

`product_images.image_path` sigue siendo `NOT NULL`. Imagen subida directamente a Cloudinary: guarda el propio `public_id`. Imagen migrada: conserva la ruta local original como respaldo. Las campañas siguen el mismo criterio en `cover_image_path`. Detalle en `docs/imagenes-cloudinary.md`.

## Orden de despliegue

1. Backup lógico completo y verificado.
2. `V9_00` (sin `BLOQUEO`).
3. `V9_01` y luego `V9_01_99` (sin `FALTANTE` ni `ERROR`).
4. `V9_02` y luego `V9_02_99` (sin `FALTANTE` ni `ERROR`).
5. Recién entonces, iniciar la versión de la aplicación que usa los campos (arranca con `ddl-auto=validate`).

No volver a ejecutar `V8_00` después de la V9: sus huellas incluyen todas las columnas de `campaigns` y cambian al agregar las nuevas.
