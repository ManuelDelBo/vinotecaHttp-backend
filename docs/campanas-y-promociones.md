# Campañas y promociones (backend y administración en Gestión)

Este documento describe el backend (Etapa 3) y cómo se administra desde el frontend, en la sección Gestión (Etapa C, repositorio `vinoteca-api`). Las promociones alimentan al motor de precios existente (`PricingEngine` / `PricingService`): el carrito, el checkout y el catálogo no calculan nada por su cuenta. Esta etapa agrega el origen real de promociones (`DatabasePromotionSource`) y la administración.

## Modelo (migración V7, `db/manual/etapa7`)

- `campaigns`: nombre, descripción, `slug` único (página pública), portada, vigencia, `active`, y la casilla `send_email_on_publish` («enviar email al publicar», desmarcada por defecto; migración V8, `db/manual/etapa8`).
- `promotions`: con o sin campaña (`campaign_id` nulo = independiente). Tipos `PERCENT_OFF`, `AMOUNT_OFF` (por unidad), `FIXED_PRICE` (el precio va por variante) y `BUY_X_PAY_Y` (2x1, 3x2).
- `promotion_variants`: variantes puntuales y, en `FIXED_PRICE`, su precio.
- `promotion_scopes`: alcances dinámicos (producto, categoría o marca completos), una fila por alcance.
- `order_items.promotion_id` pasa a tener clave foránea (`ON DELETE SET NULL`).

## Alcances de una promoción

Una promoción puede combinar:

- **Variantes puntuales** (`promotion_variants`): solo esas variantes; no se suma ninguna otra. Es el único alcance con precio fijo.
- **Producto, categoría o marca completos** (`promotion_scopes`, una fila por alcance): dinámicos. Se resuelven al consultar los precios con los datos de hoy, así que una variante creada después, un producto nuevo en la categoría o marca, o un producto movido de categoría o marca entra o sale sin tocar nada.

Si la categoría o la marca asociada se desactiva, sus productos dejan de recibir esa promoción mientras esté inactiva; al reactivarla vuelve a aplicarse (si la promoción sigue activa y vigente). Los demás alcances de la misma promoción no se ven afectados.

Una variante que coincide con varios alcances de la misma promoción cuenta una sola vez. Si es alcanzada por promociones distintas, gana el menor importe final sin acumular (reglas del motor, sin cambios). `BUY_X_PAY_Y` sigue contando por variante. `FIXED_PRICE` solo admite variantes puntuales (el precio es por variante). Un descuento por unidad (`AMOUNT_OFF`) que dejaría una variante gratis se ignora para esa variante. La resolución la hace `PromotionResolver` (dos consultas por lote: puntuales y dinámicas).

Endpoints (`PROMOTION_MANAGE_SCOPE`): `POST /api/promotions/{id}/scopes` (`{"scopes":[{"type":"PRODUCT|CATEGORY|BRAND","targetId":"..."}]}`), `DELETE /api/promotions/{id}/scopes/{type}/{targetId}` y `GET /api/promotions/{id}/scopes` (`PROMOTION_READ`); también se aceptan `scopes` al crear.

## Reglas

- Mejor precio: gana el menor importe entre minorista, mayorista y las promociones vigentes; sin acumulación. Empate: promoción > mayorista > minorista; entre promociones, la de menor id. Una promoción que no mejora el precio de lista no se aplica.
- X por Y cuenta unidades de la **misma variante**.
- Vigencia por fechas, sin tareas programadas: inicio inclusivo, fin exclusivo, hora de Argentina (`Clock` de `AppTime`); no se usa el reloj de MySQL ni se cambia ninguna zona horaria.
- Una promoción de campaña se aplica solo si la campaña está publicada y vigente. La vigencia de la promoción no puede exceder la de la campaña.
- Solo participan variantes activas de productos activos. «Agregar todas las variantes de un producto» es una acción manual: las variantes creadas después no se agregan solas.
- Una campaña no se publica sin al menos una promoción. Publicar una campaña **no** activa sus promociones; solo envía un correo si se pidió (ver «Correo al publicar»).

## Endpoints

Administración (permisos `CAMPAIGN_*` / `PROMOTION_*`):

| Método y ruta | Permiso |
|---|---|
| `POST /api/campaigns`, `PUT /api/campaigns/{id}`, `GET /api/campaigns/{id}`, `GET /api/campaigns` | `CAMPAIGN_CREATE` / `_UPDATE` / `_READ` / `_LIST` |
| `POST /api/campaigns/{id}/activate`, `/deactivate` | `CAMPAIGN_ACTIVATE` / `_DEACTIVATE` |
| `POST`/`DELETE /api/campaigns/{id}/cover` | `CAMPAIGN_UPDATE` |
| `POST /api/promotions`, `PUT /{id}`, `GET /{id}`, `GET` | `PROMOTION_CREATE` / `_UPDATE` / `_READ` / `_LIST` |
| `POST /api/promotions/{id}/activate`, `/deactivate` | `PROMOTION_ACTIVATE` / `_DEACTIVATE` |
| `POST /api/promotions/{id}/variants`, `DELETE .../variants/{variantId}`, `POST .../variants/products/{productId}` | `PROMOTION_MANAGE_SCOPE` |
| `POST`/`DELETE /api/promotions/{id}/scopes` (producto, categoría o marca completos) | `PROMOTION_MANAGE_SCOPE` |
| `GET /api/promotions/{id}/scopes` | `PROMOTION_READ` |

Públicos (sin sesión, solo lo vigente): `GET /api/catalog/campaigns`, `/api/catalog/campaigns/{slug}`, `/api/catalog/promotions`, `/api/catalog/promotions/variants/{variantId}`.

## Administración en Gestión (frontend)

Las pantallas viven en `/management` (carga diferida) y cada ruta se habilita por permiso, no por rol: ADMIN y EMPLOYEE entran según los permisos de su sesión (el backend vuelve a validar todo).

| Pantalla | Ruta | Permiso |
|---|---|---|
| Listado de campañas | `/management/campaigns` | `CAMPAIGN_LIST` |
| Alta / edición de campaña | `/management/campaigns/new`, `/:id/edit` | `CAMPAIGN_CREATE` / `CAMPAIGN_UPDATE` |
| Detalle de campaña | `/management/campaigns/:id` | `CAMPAIGN_READ` |
| Listado de promociones | `/management/promotions` | `PROMOTION_LIST` |
| Alta / edición de promoción | `/management/promotions/new`, `/:id/edit` | `PROMOTION_CREATE` / `PROMOTION_UPDATE` |
| Detalle de promoción | `/management/promotions/:id` | `PROMOTION_READ` |

### Campañas

- **Listado:** paginado en el backend, más nuevas primero, con filtro por publicación (todas, publicadas, no publicadas). Página y filtro viajan en la URL.
- **Formulario:** nombre, descripción, `slug` (si se deja vacío lo genera el backend), vigencia (fecha y hora de Argentina), portada y, solo con `CAMPAIGN_SEND_EMAIL`, la casilla «Enviar email al publicar la campaña» (desmarcada por defecto).
- **Detalle:** datos, estado, publicar o despublicar con confirmación (avisa del correo si corresponde y, si no se envió, explica por qué) y la sección «Promociones de la campaña».
- **Promociones de la campaña:** lista las de la campaña con su estado efectivo, permite quitarlas de la campaña, incorporar una existente y **crear una nueva** (ver más abajo).
- Una campaña no se puede publicar sin al menos una promoción.

### Promociones

- **Listado:** paginado en el backend, con los únicos filtros que soporta (`active`, `campaignId`, `independent`), combinables: activación (todas, activas, inactivas) y origen (todas, independientes o una campaña). Muestra nombre, tipo, estado efectivo, vigencia, campaña y resumen de alcances. No hay búsqueda por texto ni filtro por tipo o por estado efectivo: requerirían cambios en el backend.
- **Estado efectivo** (lo que de verdad pasa en la tienda, distinto de «activa»): *Aplicándose*, *Activa, no se aplica* (con el motivo: su campaña no está publicada o vigente, o ninguna de sus variantes está activa), *Programada*, *Vencida* e *Inactiva*. Si la campaña no se puede consultar, se indica «campaña sin verificar».
- **Tipos:**
  - `PERCENT_OFF`: porcentaje de descuento (mayor que 0 y hasta 100, hasta 2 decimales).
  - `AMOUNT_OFF`: importe de descuento **por unidad**, menor que el precio de cada variante.
  - `FIXED_PRICE`: precio promocional por variante (menor que el precio de lista); solo admite variantes puntuales.
  - `BUY_X_PAY_Y`: se llevan de 2 a 100 unidades y se paga al menos 1 y menos de las que se llevan (2x1, 3x2).
- **Formulario:** muestra solo los campos del tipo elegido y valida con las mismas reglas que el backend, que sigue decidiendo. Al crear, el fin tiene que ser futuro; al editar, solo si cambian las fechas. Una promoción de campaña tiene que quedar dentro de la vigencia de la campaña. Cambiar el tipo de una promoción existente avisa lo que provoca: dejar `FIXED_PRICE` borra los precios promocionales y pasar a `FIXED_PRICE` con productos, categorías o marcas completos no se permite.
- **Activación:** desde el detalle, con confirmación. Exige que no haya vencido, que tenga al menos una variante o alcance y, en `FIXED_PRICE`, el precio de cada variante; si el backend la rechaza, el motivo se muestra tal cual.
- **Vigencia y activación (resumen):** inicio inclusivo, fin exclusivo, hora de Argentina; no hay tareas programadas. Una promoción se aplica solo si está activa y vigente y, si pertenece a una campaña, la campaña está publicada y vigente.

### Alcances (variantes, productos, categorías y marcas)

- **Alta:** se pueden elegir los alcances iniciales y viajan en el mismo `POST` que los datos (en `FIXED_PRICE`, con el precio de cada variante).
- **Detalle:** con `PROMOTION_MANAGE_SCOPE` se agregan y quitan (quitar pide confirmación); sin ese permiso se ve en solo lectura. Cada operación actualiza el detalle. En `FIXED_PRICE` las variantes sin precio se marcan y el precio se puede completar o corregir.
- **Selectores:** las variantes se buscan por nombre de producto (se muestra producto, variante y precio de lista), los productos se buscan por nombre y las categorías y marcas se filtran de la lista de activas. Lo ya asociado aparece marcado y no se puede agregar de nuevo. Los cuatro tipos de alcance se distinguen con insignia y color, siempre con texto.
- Solo se pueden agregar variantes activas de productos activos, y productos, categorías y marcas activos. Productos, categorías y marcas son dinámicos (ver «Alcances de una promoción»). «Agregar todas las variantes de un producto» existe en el backend pero no tiene pantalla.

### Crear una promoción desde una campaña

En el detalle de la campaña, «Crear promoción» (con `PROMOTION_CREATE`; no aparece en campañas vencidas) abre `/management/promotions/new?campaignId=<id>&returnUrl=/management/campaigns/<id>`. El formulario:

1. Precarga la campaña y la muestra bloqueada.
2. Parte de su vigencia y no deja salirse de ella.
3. Permite los cuatro tipos y elegir los alcances iniciales, con los precios por variante en `FIXED_PRICE`.
4. Crea todo con un único `POST` que incluye `campaignId`.
5. Al guardar o cancelar vuelve a la campaña, y su lista de promociones se carga de nuevo.

`returnUrl` solo se acepta si es una ruta interna de `/management` (sin `//`, esquemas, `..` ni caracteres de control); cualquier otro valor se ignora y se vuelve al detalle de la promoción creada. Un `campaignId` que no es un UUID se ignora y el formulario lo avisa.

## Correo al publicar

Es la única forma de correo de campañas: no hay envío manual, reenvío, programación, historial ni seguimiento.

- La casilla «Enviar email al publicar la campaña» (`sendEmailOnPublish`) se guarda con la campaña y viene desmarcada. Solo puede marcarla o desmarcarla quien tiene `CAMPAIGN_SEND_EMAIL` (ADMIN); si un EMPLOYEE intenta cambiarla, el backend responde 403. Editar sin enviar el campo conserva el valor guardado.
- Al publicar (`POST /api/campaigns/{id}/activate`), si la casilla está marcada **y** quien publica tiene `CAMPAIGN_SEND_EMAIL` **y** la campaña ya está vigente (inicio inclusivo, fin exclusivo, hora de Argentina), se envía un correo a los clientes activos con correo verificado. El permiso se lee de la sesión que valida el backend, nunca de lo que mande el cliente.
- Si la campaña todavía no empezó, se publica igual, **no** se envía y la respuesta lo explica (`emailOutcome.code = NOT_STARTED`). No se envía después de forma automática (no hay tareas programadas); para enviar hay que despublicar y volver a publicar con la campaña vigente.
- Un EMPLOYEE puede publicar una campaña marcada por un ADMIN: se publica sin enviar (`NOT_ALLOWED`) y la casilla se conserva.
- Tampoco se envía si `MAIL_ENABLED` o `app.mail.promotions-enabled` están desactivados, o si no hay destinatarios (`MAIL_DISABLED`, `PROMOTIONS_DISABLED`, `NO_RECIPIENTS`); en todos esos casos la publicación se completa.
- El envío corre después de confirmar la publicación, en un hilo aparte. Un fallo (SMTP, cola llena) se registra solo en el log del servidor y nunca revierte ni bloquea la publicación. La casilla se «consume» al iniciar el envío (se desmarca), así que publicar de nuevo no repite el correo ni lo duplican dos publicaciones simultáneas (la fila se bloquea durante la publicación).
- Contenido: nombre de la campaña, descripción breve (hasta ~300 caracteres) y el enlace `/campaigns/{slug}`.
- `emailOutcome` solo viene en la respuesta de publicar cuando la casilla estaba marcada.

### Prueba pendiente: envío real del correo al publicar

Todo lo anterior está cubierto con pruebas automáticas (el servicio de correo se simula) y la migración V8 está aplicada en desarrollo, pero **todavía no se probó un envío real de punta a punta**: en desarrollo no hay aún una campaña con promociones asociadas, y publicar exige al menos una. Cuando exista una (vigente, con la casilla «Enviar email al publicar la campaña» marcada, publicada por un ADMIN y con `MAIL_ENABLED` y `app.mail.promotions-enabled` activos hacia el buzón de pruebas), verificar: que llegue un solo correo por cliente con el correo verificado, que el nombre, la descripción breve y el enlace `/campaigns/{slug}` sean correctos, y que al volver a publicar no se envíe de nuevo.
