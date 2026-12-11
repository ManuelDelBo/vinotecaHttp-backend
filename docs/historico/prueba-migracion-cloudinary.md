# Primera prueba controlada: migrar una sola imagen

> **Documento histórico.** La migración terminó el 3/12/2026 y el almacenamiento local se retiró: estos pasos ya no se pueden ejecutar. Ver [imagenes-cloudinary.md](../imagenes-cloudinary.md).

**Estado: preparado, no ejecutado.** El paso 5 requiere autorización expresa. El proveedor sigue en `local` durante toda la prueba.

Todos los comandos se ejecutan en PowerShell, en la **misma ventana**, desde la raíz del backend.

## Qué imagen se va a subir

`-Limit 1` toma la primera imagen sin `public_id` por orden de `id`; no se puede elegir otra. En la base de desarrollo (3/12/2026):

| Dato | Valor |
|---|---|
| Fila | `product_images.id = 3`, no es la principal |
| Producto | Rutini Encuentro Malbec (`4341851a-b0c9-4988-86ab-3f2e5dfddbe5`, activo) |
| Archivo | `uploads/products/935a902b-f546-4cda-9a73-391342f67636.webp`, 21330 bytes |
| SHA-256 | `e7a8259b73b0846328fc3d6fe642470dc4e12f46cab1a970b637c9625235831a` |
| `public_id` previsto | `vinoteca-dev/products/eee7902d-0ad2-495d-930e-14f7dad6feba-e7a8259b73b0` |

Si el dry-run del paso 4 muestra otra primera fila, detenerse.

## 1. Configuración del `.env`

Se revisa a mano; no copiar los valores a ningún informe, chat ni captura.

| Variable | Debe tener |
|---|---|
| `DB_PORT` | `3307` (MySQL de Docker; en el 3306 hay otro MySQL) |
| `DB_NAME` | `corralon_db` |
| `DB_USER`, `DB_PASSWORD` | los actuales |
| `JWT_SECRET`, `JWT_EXPIRATION` | los actuales |
| `CLOUDINARY_CLOUD_NAME`, `CLOUDINARY_API_KEY`, `CLOUDINARY_API_SECRET` | las de la cuenta de desarrollo, sin comillas ni espacios (las comillas se tomarían como parte del valor) |
| `CLOUDINARY_FOLDER` | `vinoteca-dev` |
| `IMAGE_STORAGE_PROVIDER` | `local` |
| `PENDING_DELETION_RETRY_ENABLED` | `false`, **solo durante la prueba** |

Con `PENDING_DELETION_RETRY_ENABLED=false` la aplicación no envía borrados automáticos a Cloudinary mientras se revisa el resultado. No afecta a los borrados que alguien pida desde la administración.

Comprobar que la ventana no tenga variables que pisen el `.env` (no debe listar nada):

```powershell
Get-ChildItem Env: | Where-Object Name -match '^(DB_|CLOUDINARY|IMAGE_STORAGE|APP_UPLOAD)' | Select-Object Name
```

## 2. Controles previos

1. Autorización para el paso 5.
2. Reiniciar el backend (IntelliJ) para que tome el código actual y el `.env`.
3. Que nadie edite productos ni campañas durante la prueba.
4. Que nadie más use la misma cuenta y carpeta de Cloudinary con una copia de esta base (ver riesgos).

Respaldo de la base y de las imágenes:

```powershell
$stamp = Get-Date -Format yyyyMMdd-HHmmss
```

```powershell
docker exec corralon-mysql sh -c 'MYSQL_PWD=$MYSQL_ROOT_PASSWORD mysqldump -uroot --single-transaction --routines --triggers --result-file=/tmp/pre-prueba.sql corralon_db'
```

```powershell
docker cp corralon-mysql:/tmp/pre-prueba.sql "..\backups-db\corralon_db_pre-prueba-$stamp.sql"
```

```powershell
docker exec corralon-mysql rm /tmp/pre-prueba.sql
```

```powershell
Copy-Item -Recurse uploads "..\backups-db\uploads-$stamp"
```

La última línea del volcado debe decir `Dump completed`:

```powershell
Get-Content "..\backups-db\corralon_db_pre-prueba-$stamp.sql" -Tail 1
```

## 3. Preparar la herramienta

`mvnw.cmd` no funciona en este repositorio (falta `.mvn/wrapper`), así que hay que indicar Java y Maven:

```powershell
$env:JAVA_HOME = "$env:USERPROFILE\.jdks\openjdk-25"
```

```powershell
$env:MAVEN_CMD = "$env:USERPROFILE\.m2\wrapper\dists\apache-maven-3.9.15-bin\4rlcemksed9vjmkvgss0jpc4po\apache-maven-3.9.15\bin\mvn.cmd"
```

Compilar una sola vez; los pasos siguientes usan `-SkipBuild`, así se ejecuta exactamente lo que se revisó. Compilar puede reiniciar el backend abierto en el IDE (devtools).

```powershell
& $env:MAVEN_CMD -B -ntp -q package -DskipTests
```

## 4. Dry-run (no llama a Cloudinary ni escribe en la base)

```powershell
.\scripts\migrate-images.ps1 -SkipBuild
```

Debe mostrar `base: jdbc:mysql://localhost:3307/corralon_db`, `carpeta Cloudinary: vinoteca-dev`, `READY: 56` y ningún otro estado salvo `ORPHAN_FILE`. En el CSV de `migration-reports/`, la primera fila debe coincidir con la tabla de arriba. Ante cualquier diferencia, detenerse.

## 5. Subir una imagen (REQUIERE AUTORIZACIÓN)

```powershell
.\scripts\migrate-images.ps1 -Mode execute -Confirm MIGRAR -Limit 1 -SkipBuild
```

Hace una subida a Cloudinary, descarga la URL para comprobarla y escribe dos campos de una fila. Esperado: `imagenes a subir: hasta 1`, `MIGRATED: 1` y código de salida `0`:

```powershell
$LASTEXITCODE
```

| Resultado | Qué quedó | Qué hacer |
|---|---|---|
| `MIGRATED` | recurso subido y fila enlazada | seguir con el paso 6 |
| `UPLOAD_FAILED` | base sin cambios; puede o no existir el recurso | revisar credenciales y red; la causa está en la consola |
| `VERIFY_FAILED` | base sin cambios; recurso subido | revisar la URL del CSV |
| `DB_FAILED` | base sin cambios; recurso subido | revisar la base |
| Se interrumpió | igual que arriba según el momento | consultar la base (paso 6.2) |

Ante cualquier resultado distinto de `MIGRATED`, **no repetir sin revisarlo antes**. Repetir es seguro respecto de duplicados: usa el mismo `public_id`, no sobrescribe y solo toca filas sin `public_id`. Todo recurso sin enlazar queda como fila abierta en `cloudinary_pending_deletions`.

## 6. Verificaciones

### 6.1 URL

```powershell
.\scripts\migrate-images.ps1 -Mode verify -SkipBuild
```

Esperado: `VERIFIED: 1`. Esta comprobación mira estado y tipo; la siguiente compara el contenido byte a byte:

```powershell
$r = Import-Csv (Get-ChildItem migration-reports\execute-*.csv | Sort-Object LastWriteTime | Select-Object -Last 1).FullName; $r | Format-List estado, public_id, secure_url
```

```powershell
Invoke-WebRequest $r.secure_url -OutFile "$env:TEMP\prueba-cloudinary.webp" -UseBasicParsing
```

Debe devolver `True`:

```powershell
(Get-FileHash "$env:TEMP\prueba-cloudinary.webp").Hash -eq (Get-FileHash uploads\products\935a902b-f546-4cda-9a73-391342f67636.webp).Hash
```

### 6.2 Base de datos

```powershell
docker exec -it corralon-mysql sh -c 'MYSQL_PWD=$MYSQL_ROOT_PASSWORD mysql -uroot corralon_db'
```

```sql
SELECT id, image_path, public_id, secure_url, principal + 0 AS principal FROM product_images WHERE id = 3;
SELECT COUNT(public_id) AS imagenes_migradas FROM product_images;
SELECT COUNT(cover_public_id) AS portadas_migradas FROM campaigns;
SELECT public_id, reason, attempts, completed_at, last_error FROM cloudinary_pending_deletions;
```

| Consulta | Esperado |
|---|---|
| Fila 3 | `image_path` sin cambios, `public_id` previsto, `secure_url` https, `principal` 0 |
| Imágenes migradas | 1 |
| Portadas migradas | 0 |
| Outbox | una fila `UPLOAD_COMPENSATION_FAILED`, `attempts` 0, **con** `completed_at` y `last_error` «ENLAZADO…» (cerrada: no es un error) |

### 6.3 API y Angular

La API debe publicar la URL de Cloudinary para esa imagen y la local para la otra:

```powershell
(Invoke-RestMethod http://localhost:8081/api/products/4341851a-b0c9-4988-86ab-3f2e5dfddbe5).images | Format-List principal, url
```

Levantar Angular, en otra ventana:

```powershell
cd C:\Users\Nano\vinoteca-api; npm start
```

1. Abrir `http://localhost:4200/products/4341851a-b0c9-4988-86ab-3f2e5dfddbe5`.
2. Abrir las herramientas del navegador, pestaña **Network**, filtro **Img**, marcar *Disable cache* y recargar.
3. Elegir la segunda foto de la galería (la migrada no es la principal).
4. Debe verse correctamente y pedirse a `res.cloudinary.com` con estado 200. La principal sigue viniendo de `localhost:8081/uploads/`.

En el listado de productos no cambia nada, porque muestra la principal. **No eliminar ni reemplazar la imagen desde la administración:** enviaría un borrado a Cloudinary.

### 6.4 Archivo local

Debe existir y conservar el SHA-256 de la tabla inicial:

```powershell
(Get-FileHash uploads\products\935a902b-f546-4cda-9a73-391342f67636.webp).Hash.ToLower()
```

### 6.5 Panel de Cloudinary (opcional)

Buscar el recurso por su `public_id`. Según el modo de carpetas de la cuenta puede no aparecer dentro de una carpeta `vinoteca-dev` en la Media Library.

## 7. Volver al almacenamiento local

El proveedor nunca cambió, así que no hay configuración que revertir y los archivos siguen en `uploads/`. Si la fila quedó enlazada y algo salió mal, en la consola de MySQL (paso 6.2):

```sql
UPDATE product_images SET public_id = NULL, secure_url = NULL
 WHERE id = 3 AND image_path = 'products/935a902b-f546-4cda-9a73-391342f67636.webp';
```

Debe afectar **una** fila. No hace falta reiniciar: repetir el paso 6.3 y comprobar que ambas URL empiezan con `/uploads/` y se ven en Angular.

Si la subida falló antes de enlazar, la base no cambió y no hay nada que revertir.

**El recurso en Cloudinary.** Revertir no lo elimina y, si la fila ya se había enlazado, ningún reintento lo hará solo. Opciones:

- **Conservarlo** (recomendado si se va a repetir la prueba): una nueva migración lo reutiliza.
- **Eliminarlo**, con autorización porque es una llamada de borrado: desde el panel de Cloudinary.

Restaurar el volcado completo es el último recurso: descarta también cualquier otro cambio hecho en la base desde el respaldo.

## 8. Cierre

1. Antes de reactivar el reintento, revisar las filas abiertas: **al reactivarlo, la aplicación las elimina de Cloudinary** (las subidas sin enlazar, pasados 15 minutos de creadas).

   ```sql
   SELECT public_id, reason, created_at FROM cloudinary_pending_deletions WHERE completed_at IS NULL;
   ```

2. Quitar `PENDING_DELETION_RETRY_ENABLED=false` del `.env` y reiniciar el backend.
3. Si la prueba fue correcta, la imagen puede quedar migrada. Desde ese momento, eliminarla desde la administración borra el recurso de Cloudinary y conserva el archivo local.

La prueba **no** autoriza migrar las otras 55 ni cambiar `IMAGE_STORAGE_PROVIDER`.

## Criterios de éxito

`MIGRATED: 1`, `VERIFIED: 1`, hash idéntico, solo la fila 3 modificada, outbox sin filas abiertas, imagen visible en Angular desde `res.cloudinary.com` y archivo local intacto.

## Riesgos pendientes

- **Nunca se probó contra Cloudinary real.** La respuesta de subida, la entrega de los bytes originales y la organización en carpetas se comprueban recién en esta prueba.
- **Cobertura parcial:** no prueba una imagen principal en listados, una portada de campaña, ni la subida o el borrado desde la aplicación.
- **Cuenta compartida:** el `public_id` se deriva del registro y del contenido. Otra copia de esta base contra la misma carpeta usaría los mismos identificadores, y un borrado desde un entorno afectaría al otro. Usar un `CLOUDINARY_FOLDER` distinto por entorno.
- **Recurso sin referencia tras revertir:** queda en Cloudinary hasta eliminarlo a mano o reutilizarlo.
- **Reintento desactivado:** mientras dure la prueba, los pendientes se acumulan sin procesarse.
