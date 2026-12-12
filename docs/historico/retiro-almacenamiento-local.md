# Retiro del almacenamiento local: auditoría y plan (3/12/2026)

> **Documento histórico** de la auditoría y el retiro del almacenamiento local de imágenes (3/12/2026). Vigente: [`../imagenes-cloudinary.md`](../imagenes-cloudinary.md).

Estado: **ejecutado el 3/12/2026**, sin commit. El inventario y el plan de abajo describen la situación previa.

Resultado: `uploads/` retirada con `git rm` (copia en `backups-db`), almacenamiento local y `/uploads/**` eliminados, credenciales de Cloudinary obligatorias, herramienta de migración conservada. Pruebas: 523 unitarias y 426 de integración sin fallos, esquema verificado, 38 comprobaciones extremo a extremo y 58 imágenes `VERIFIED`. Las pantallas de administración se revisaron en modo lectura.

## 1. Inventario

| Elemento | Cantidad | Estado |
|---|---|---|
| Imágenes de producto (`product_images`) | 57 | todas con `public_id` y `secure_url` |
| Portadas (`campaigns`) | 1 | con `cover_public_id` y `cover_secure_url` |
| Filas que dependen de un archivo local | 0 | |
| Productos / sin imagen / sin una única principal | 31 / 0 / 0 | |
| Outbox | 58 filas | 0 abiertas |
| Imágenes migradas con copia en `uploads/` | 56 | hash igual al de Cloudinary |
| Imágenes subidas directo a Cloudinary | 2 (Viñas de Balbo) | sin copia en `uploads/`, `image_path = public_id` |
| Archivos en `uploads/` | 57 | 56 imágenes y `products/.gitkeep`; **los 57 están versionados en Git** |

Detalle por imagen: `migration-reports/inventario-imagenes-20261203.csv` (no se versiona).

No hay otras columnas con imágenes: solo `product_images` (`image_path`, `public_id`, `secure_url`), `campaigns` (`cover_*`) y el outbox.

## 2. Pruebas

| Prueba | Resultado |
|---|---|
| Unitarias | 530, 0 fallos |
| Integración | 427, 0 fallos |
| Extremo a extremo contra Cloudinary real, aislada | 37 comprobaciones, 0 fallos |
| `-Mode verify` sobre la base real | 58 `VERIFIED` |
| Angular, vistas públicas (inicio, catálogo, ofertas, campaña, detalle) | todas las imágenes desde Cloudinary, 0 pedidos a `/uploads/` |

La prueba extremo a extremo usó un backend aparte (8097), una base vacía descartable y la carpeta `vinoteca-e2e`, que quedó vacía. Cubrió alta con varias imágenes, cambio de principal, reemplazo, eliminación, límites, baja de producto, portada (alta, reemplazo, quitar), errores de Cloudinary (clave inválida solo en ese proceso), recursos en uso y reintentos del outbox. Para no esperar los plazos del reintento, se adelantaron fechas en la base descartable.

**No probado:** las pantallas de administración de Angular (hace falta iniciar sesión) y un corte de red real hacia Cloudinary (cubierto con dobles en las pruebas automáticas).

### Comportamientos a conocer

- Productos y campañas **no se borran**: se desactivan y conservan sus imágenes.
- No hay "reemplazar imagen" de producto: se sube la nueva y se borra la vieja. Con 5 imágenes hay que borrar primero.
- El alta de un vino es en dos pasos: si Cloudinary falla, el producto puede quedar sin fotos.
- Tras 10 intentos fallidos, un pendiente del outbox queda abierto y hay que revisarlo a mano.
- Ajeno a imágenes: crear un producto sin descripción da 409 (la API la acepta vacía, la base no).

## 3. Qué se propone cambiar o eliminar

### Código de producción

| Archivo | Acción |
|---|---|
| `imageStorage/storage/LocalImageStorage.java` | eliminar |
| `config/WebConfig.java` | eliminar (solo sirve `/uploads/**`) |
| `auth/SecurityConfig.java` | quitar el permiso de `/uploads/**` |
| `imageStorage/model/ImageProvider.java`, `config/ImageStorageProperties.java` | eliminar: un solo proveedor |
| `imageStorage/ImageStorageGateway.java`, `ImageOperation.java`, `model/ImageRef.java` | simplificar: sin rama local |
| `imageStorage/model/StoredImage.java` | quitar `local(...)` |
| `imageStorage/model/ImageUrls.java` | devolver solo `secure_url` |
| `imageStorage/config/ImageStorageConfig.java` | sin credenciales, el backend no arranca (hoy arranca en local) |
| `application.yaml` | quitar `app.upload.dir` y `app.storage.provider` |
| `imageStorage/migration/*`, `scripts/migrate-images.ps1` | eliminar **en una etapa posterior**: sirven para recuperar desde una copia de `uploads/` |

Se conservan: las columnas `image_path` y `cover_image_path` (en las filas migradas guardan la ruta original, útil para recuperar), el campo `imagePath` de la API (Angular lo recibe pero muestra `url`), el outbox y `ImageFileSupport`. **Angular no necesita cambios. La base no necesita cambios.**

### Configuración y documentación

| Archivo | Acción |
|---|---|
| `compose.yaml` | quitar el volumen `./uploads`, `APP_UPLOAD_DIR` e `IMAGE_STORAGE_PROVIDER` |
| `.env.example` | quitar `IMAGE_STORAGE_PROVIDER`; marcar `CLOUDINARY_*` como obligatorias |
| `.gitignore` | reemplazar las reglas de `uploads/**` (y su comentario) por `uploads/` |
| `.dockerignore` | conservar `uploads/` mientras la carpeta exista en alguna máquina |
| `docs/imagenes-cloudinary.md`, `docs/guia-final.md` | actualizar |
| `docs/prueba-migracion-cloudinary.md` | marcar como histórico |
| `db/manual/etapa9/` | conservar; advertir que su reversión ya no es utilizable |

### Pruebas

Eliminar `LocalImageStorageTest`. Adaptar `ImageOperationTest`, `ImagePublicUrlTest`, `CampaignCoverStorageTest`, `FakeImageStorage`, `AbstractMySqlIntegrationTest`, `ProductImageIntegrationTest`, `CampaignAdminIntegrationTest`, `CloudinaryStorageIntegrationTest` e `ImageMigrationIntegrationTest`: las de integración deben usar un almacenamiento de Cloudinary simulado.

### Archivos

`uploads/` (57 archivos), con `git rm`.

## 4. Respaldos

En `..\backups-db\` (fuera del repositorio):

| Respaldo | Verificación |
|---|---|
| `corralon_db_cloudinary-20261203-final.sql` (+ `.sha256`) | restaurado en un MySQL descartable: 29 tablas idénticas |
| `cloudinary-20261203-final\` (+ `.sha256`) | 58 imágenes descargadas, nombradas por `public_id` |
| `uploads-20261203-final\` | 57 archivos iguales a los originales |

El dump contiene datos de usuarios: no subirlo a Git. Conviene una segunda copia en otro disco. **Estos respaldos no se actualizan solos:** toda imagen subida después existe únicamente en Cloudinary hasta repetirlos.

## 5. Procedimiento de limpieza

0. **Decisiones previas** (ver sección 7) y commit de la integración actual, con autorización. Sin ese commit no hay punto de retorno del código.
1. **Respaldos** de la sección 4, repetidos en el momento y verificados.
2. **Control de datos** (debe dar 0 en las tres):
   ```sql
   SELECT COUNT(*) FROM product_images WHERE public_id IS NULL OR secure_url IS NULL;
   SELECT COUNT(*) FROM campaigns WHERE cover_image_path IS NOT NULL AND (cover_public_id IS NULL OR cover_secure_url IS NULL);
   SELECT COUNT(*) FROM cloudinary_pending_deletions WHERE completed_at IS NULL;
   ```
   Y `.\scripts\migrate-images.ps1 -Mode verify` sin `VERIFY_FAILED`.
3. **Ensayo sin borrar:** mover `uploads/` fuera del repositorio, reiniciar y revisar Angular (público y administración). Volver atrás es devolver la carpeta.
4. **Código y configuración** (sección 3), con todas las pruebas en verde y la prueba extremo a extremo repetida.
5. **Borrado:** `git rm -r uploads` en un commit separado.
6. **Cierre:** la carpeta apartada en el paso 3 se borra solo cuando lo autorices. Los respaldos se conservan.

## 6. Recuperación

| Situación | Cómo se recupera |
|---|---|
| El ensayo o el código fallan | devolver la carpeta; `git revert` de los commits |
| Hacen falta los archivos de `uploads/` | `git checkout <commit anterior> -- uploads` o la copia de `backups-db` |
| Se perdió un recurso en Cloudinary | volver a subir el archivo de `cloudinary-…-final\` **con el mismo `public_id`** desde la consola de Cloudinary. La URL guardada incluye una versión: comprobar que responde y, si no, actualizar `secure_url` (con backup previo) |
| Se perdió la base | restaurar el dump |

No existe una herramienta que restaure en bloque desde `cloudinary-…-final\`. Si se considera necesaria, hay que escribirla antes del paso 5.

Volver a `IMAGE_STORAGE_PROVIDER=local` hoy solo cambia dónde se guardan las imágenes nuevas: las existentes se siguen sirviendo desde Cloudinary.

## 7. Decisiones pendientes

1. **Equipo:** `uploads/` está en Git (56 imágenes también en `main`). Si alguien tiene una base que todavía usa rutas locales, borrar la carpeta le deja las imágenes rotas.
2. **Credenciales obligatorias:** ¿el backend debe negarse a arrancar sin `CLOUDINARY_*`? Se recomienda que sí.
3. **Carpeta de Cloudinary:** cada base independiente debería usar su propio `CLOUDINARY_FOLDER`; si dos comparten recursos, un borrado en una afecta a la otra.
