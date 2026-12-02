# Campañas y promociones (Etapa 3, backend)

Las promociones alimentan al motor de precios existente (`PricingEngine` / `PricingService`): el carrito, el checkout y el catálogo no calculan nada por su cuenta. Esta etapa agrega el origen real de promociones (`DatabasePromotionSource`) y la administración.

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

Públicos (sin sesión, solo lo vigente): `GET /api/catalog/campaigns`, `/api/catalog/campaigns/{slug}`, `/api/catalog/promotions`, `/api/catalog/promotions/variants/{variantId}`.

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
