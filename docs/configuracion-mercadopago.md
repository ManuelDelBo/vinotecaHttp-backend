# Mercado Pago Checkout Pro con Orders API

Hoy se usa **solo Sandbox, sin dinero real**; la configuracion de produccion existe pero esta vacia. El backend crea
orders, recibe webhooks firmados, consulta la order a Mercado Pago, confirma o rechaza el pago, registra reembolsos y
contracargos, concilia y protege el vencimiento. **La validacion en Sandbox esta en curso**: hubo compras de prueba aprobadas (ver «Sandbox permanente» al final) y quedan
puntos sin confirmar (ver «Pendiente de confirmar en Sandbox»). En el frontend, Mercado Pago solo se ofrece con
`mercadoPagoEnabled: true`, que hoy esta unicamente en `environment.ts` (desarrollo); en produccion esta apagado.
**No habilitarlo para clientes reales.**

## Variables

`MERCADOPAGO_ENABLED` (`false` por defecto) y `MERCADOPAGO_MODE` (`test` por defecto, o `production`; cualquier otro
valor lo deja no disponible). El resto lleva el sufijo del entorno, `_TEST` o `_PRODUCTION`:

| Variable | Para que |
|---|---|
| `MERCADOPAGO_ACCESS_TOKEN_*` | token, solo en el backend |
| `MERCADOPAGO_WEBHOOK_SECRET_*` | clave secreta de los webhooks (panel de la aplicacion). Sin ella el webhook no procesa nada |
| `MERCADOPAGO_COLLECTOR_ID_*` | User ID numerico de la cuenta que cobra |
| `MERCADOPAGO_APPLICATION_ID_*` | opcional: si esta, se rechazan las orders que informen otra aplicacion |
| `MERCADOPAGO_RETURN_URL_*` | URL https publica de retorno |

Solo en `test` siguen valiendo `MERCADOPAGO_COLLECTOR_ID` y `MERCADOPAGO_RETURN_URL` sin sufijo. Ningun entorno toma
valores del otro, y en `production` se rechazan un token o un secreto iguales a los de `test`. El pais (`site-id`) y
los dominios de pago permitidos (`checkout-hosts`) estan por entorno en `application.yaml`.

## Verificacion de la cuenta

Antes del primer uso del token se consulta `GET https://api.mercadolibre.com/users/me`: el `id` y el `site_id` tienen
que ser los configurados. En `test` ademas hace falta el tag `test_user` y `test_data.test_user = true` (campos
observados en la respuesta real; no se encontro documentacion oficial). Si no se puede comprobar, no se llama a Orders
API: los pedidos y su stock se conservan. Un resultado correcto se recuerda hasta reiniciar; uno incorrecto se vuelve a
intentar despues de un minuto.

## Pasar a produccion

1. Cerrar o dejar vencer las orders de prueba abiertas: con las credenciales de produccion no se pueden consultar, y un
   pedido vencido con una order sin confirmar **no se cancela**.
2. Usar una base sin datos de prueba.
3. Cargar las variables `*_PRODUCTION` y configurar el webhook en modo productivo en el panel.
4. Cambiar `MERCADOPAGO_MODE=production` y reiniciar.
5. En el frontend, `mercadoPagoEnabled` y `mercadoPagoMode: 'production'` en `environment.production.ts`.

## Webhook y conciliacion

La URL de avisos no es una variable: con Orders API se configura en el panel de Mercado Pago (Webhooks, modo Prueba,
evento «Order»). Tiene que ser una URL publica https que llegue a `POST /api/payments/mercadopago/webhook`.
Conciliacion opcional (no secretos): `app.mercadopago.reconciliation.enabled` (por defecto `true`), `interval-ms`
(300000) e `initial-delay-ms` (120000).

Endpoint: `POST /api/payments/order/{id}/mercadopago/checkout` (solo el dueño del pedido, sin cuerpo). Devuelve
`checkoutUrl` y hasta cuando sirve (2 minutos antes que el pedido).

## Credenciales: contradiccion sin resolver

Consultado el 2026-12-09:

- La [guia de pruebas](https://www.mercadopago.com.ar/developers/en/docs/checkout-pro-orders/integration-test-introduction)
  indica usar las **credenciales de prueba de la aplicacion**.
- La [referencia de crear order](https://www.mercadopago.com.ar/developers/en/reference/online-payments/checkout-pro/create-order/post),
  en el error 401, dice que no se admiten credenciales de prueba y que se usen **usuarios de prueba con credenciales
  productivas**.
- El Access Token de prueba tambien empieza con `APP_USR`: **el prefijo no distingue** una cuenta ficticia de una real.

Regla del proyecto: nunca credenciales productivas de una cuenta real de cobro.

## Prueba controlada (requiere autorizacion previa)

1. En «Tus integraciones» crear la aplicacion de Checkout Pro (Orders). Elegir el entorno **Prueba** y anotar el User ID
   de la cuenta de prueba.
2. Cargar las variables en el `.env` local, sin compartirlas ni versionarlas. Mantener `MAIL_ENABLED=false`.
3. Probar primero con el Access Token de **prueba** de la aplicacion.
4. Solo si responde 401: crear un **usuario de prueba vendedor**, entrar con ese usuario ficticio, crear su aplicacion y
   usar sus credenciales. Confirmar antes que el User ID es el del usuario de prueba y ponerlo en
   `MERCADOPAGO_COLLECTOR_ID`: el backend rechaza orders de otra cuenta (la order llega a crearse, pero el enlace no se
   entrega).
5. Crear **una** order desde un pedido de prueba y revisar la respuesta. Para pagar: ventana de incognito, sin sesion,
   [tarjetas de prueba](https://www.mercadopago.com.ar/developers/en/docs/your-integrations/test/cards) y titular `APRO`,
   `OTHE` o `CONT`. Sin webhooks el pedido **no** pasara a pagado.

Confirmar en esa prueba: si `atm` es un tipo valido para excluir, la duracion minima, que `user_id` es la cuenta que
cobra, el dominio de `checkout_url`, la respuesta al repetir una clave de idempotencia y si se puede reintentar dentro
de la misma order.


## Webhooks (etapa de confirmacion de pagos)

`POST /api/payments/mercadopago/webhook`: publico, sin sesion. Responde: `404` si la integracion esta apagada, `503` si
falta algo de la configuracion (nombre de la variable en el log, nunca el valor) o si no se pudo consultar a Mercado
Pago (asi lo reenvia), `401` ante una firma ausente o invalida, `413` si el cuerpo supera 64 KB, `200` en el resto.

Procesamiento:

1. **Firma** (`MercadoPagoSignature`, tomada del validador oficial del SDK de Node, `src/utils/webhook/index.ts`):
   manifiesto `id:<data.id>;request-id:<x-request-id>;ts:<ts>;`, HMAC-SHA256 en hexadecimal con el secreto, comparacion
   en tiempo constante, tolerancia de 5 minutos del `ts`. Los valores se usan **tal cual llegaron** (sin minusculas ni
   recortes). Diferencia con el SDK: `data.id` y `x-request-id` son obligatorios (el SDK los omite del manifiesto si
   faltan). Sin firma valida no se consulta nada ni se guarda nada.
2. Solo se atienden avisos `type=order` cuyo `data.id` del cuerpo coincida con el de la URL (el firmado) y tenga forma
   de identificador (letras, numeros, `-` y `_`).
3. Se anota el aviso (`mp_webhook_events`, sin cuerpo ni cabeceras) y se **consulta la order** (`GET /v1/orders/{id}`)
   con el token del entorno activo. El contenido del aviso nunca decide nada.
4. Se comprueba que la order es del pedido: referencia externa, importe, moneda ARS, cuenta que cobra y, si esta
   configurada, la aplicacion. Si no coincide, no se aplica nada y se alerta (`PAYMENT_ALERT`).
5. Con el pedido bloqueado (el mismo lock que pago, cancelacion y vencimiento):
   - `processed` con un pago `processed` por el importe exacto: `PaymentService.approve` (idempotente; no toca el stock,
     que ya estaba reservado). Si el pedido esta cancelado, vencido o con otro medio, **no se aplica**: se marca la
     transaccion `requires_review` y se alerta al personal para que la devuelva desde el panel.
   - `failed`, `canceled`, `expired`: cae el intento (el pago queda rechazado) y el cliente puede reintentar.
   - `processing`, `action_required` con un pago en curso o un estado desconocido: no cambia nada; el pedido y su stock
     se conservan. A las 48 horas en proceso se alerta una sola vez.
   - Reembolsos y contracargos: se guardan en `mp_adjustments` y se alerta; el pedido y el stock no cambian solos.
   - Una respuesta mas vieja (`last_updated_date`) que la ya guardada, o sin fecha cuando ya habia una, se ignora.
6. **Vencimiento y cancelacion**: antes de cancelar un pedido vencido con una order de Mercado Pago, se consulta. Se
   cancela solo con certeza (order cerrada, o abierta sin ningun intento de pago, que entonces se cancela tambien en
   Mercado Pago con `POST /v1/orders/{id}/cancel`). Con un pago en proceso, un estado no reconocido o sin poder
   consultar, **no se cancela** y se reintenta cada minuto. La cancelacion manual se frena mientras el ultimo estado
   guardado sea «en proceso».
7. **Conciliacion** (cada 5 minutos, 50 orders por vuelta): vuelve a consultar las orders que pueden cambiar, recupera
   avisos perdidos y cancela en Mercado Pago las orders abiertas de pedidos cancelados, vencidos o reemplazados.

No hay migracion en esta etapa: se usan las tablas de V20. Los avisos con firma invalida **no se guardan** (cualquiera
puede enviarlos).

## Diagnostico de la firma sin pagar (requiere autorizacion previa)

Solo con `MERCADOPAGO_MODE=test`, un aviso rechazado por `MISMATCH` registra
`coincideConDataIdEnMinusculas=true|false`. Se rechaza con `401` en los dos casos. En produccion no se calcula.

**Opcion A: simulador del panel** (no crea orders ni pagos). Los pasos salen de un resumen de la documentacion: hay que
confirmarlos en el panel.

1. Reiniciar el backend aislado con `--app.mercadopago.enabled=true` (apagado responde `404` sin mirar la firma). El
   frontend sigue apagado; correo, vencimiento, conciliacion y borrados de Cloudinary tambien.
2. En Developers: Tus integraciones > la aplicacion > Webhooks. Confirmar la URL publica y el evento `Order`.
3. «Simular notificacion»: evento `Order`, Data ID inventado **con mayusculas**, por ejemplo `ORDTST01PRUEBAFIRMA0000`.
4. Leer el log del backend y el estado que muestra el panel.

| Resultado | Lectura |
|---|---|
| `200` | La firma es valida. Se consulta esa order inexistente (`GET`, junto con la identidad) y queda una fila `NOT_FOUND` en `mp_webhook_events` |
| `503` | La firma es valida, pero fallo la consulta a Mercado Pago |
| `MISMATCH ... =true` | El manifiesto pide `data.id` en minusculas |
| `MISMATCH ... =false` | Revisar primero el secreto; tambien podria ser otro manifiesto |
| `TIMESTAMP_OUT_OF_TOLERANCE` | La firma es valida y falla la antiguedad del `ts` |
| `MISSING_*` o `MALFORMED` | El simulador no firma o no envia los datos: usar la opcion B |

No esta confirmado que el simulador ofrezca `Order`, que firme, ni que firme igual que un aviso real.

**Opcion B: aviso real por vencimiento** (sin pago). Con un pedido nuevo al que le queden pocos minutos, generar el
checkout y no pagar: al vencer la order, Mercado Pago avisa (observado el 2026-12-09). Crea una order externa (`POST`) y,
si la firma es valida, actualiza la base aislada.

### Evidencia al 2026-12-10

- Simulacion `Order` del panel (Prueba): firma **valida** con el algoritmo actual y `data.id` en mayusculas. Respondio
  `503` porque la consulta de un ID inventado devuelve `400`.
- El secreto de `.env` coincide con el del panel de Prueba (verificado a la vista) y `.env` no cambia desde antes de
  los rechazos. Produccion esta desactivada en el panel.
- Sigue sin explicar: los dos avisos reales del 2026-12-09 23:43 rechazados con `MISMATCH`. Los avisos reales podrian
  firmarse distinto que los simulados (`data.id` en minusculas, otro manifiesto u otra clave). Sin verificar.
- Las credenciales de Prueba, el token y las orders son de la aplicacion `630690682797238` (vendedor `3919913752`).
  Falta confirmar que la pantalla de Webhooks, de donde sale la clave, sea de esa misma aplicacion.
- La documentacion de Orders pide `data.id` en minusculas en el manifiesto; el SDK de Node no lo hace.
- Siguiente paso, solo lectura: abrir un aviso real en el historial de notificaciones y, si muestra `x-signature` y
  `x-request-id`, comparar las variantes sin conexion. No reenviar sin autorizacion.

## Pendiente de confirmar en Sandbox

- Que Orders API firme con el manifiesto del SDK (`id:…;request-id:…;ts:…;`) y que el `data.id` de la URL sea el
  identificador de la order; si el `ts` viene en segundos o milisegundos (se admiten ambos por la cantidad de digitos);
  si los reintentos conservan el `ts` (si no, caen fuera de la tolerancia y los recupera la conciliacion).
- Si el entorno de prueba envia webhooks reales y si el simulador del panel firma.
- Los valores reales de `action` (solo se vieron `order.processed` y `order.charged_back`); el sistema no depende de ellos.
- Los estados reales de `status` y `status_detail` de orders y pagos (se usan `created`, `action_required`/`waiting_payment`,
  `processing`, `processed`, `failed`, `canceled`, `expired`, `refunded`, `charged_back`) y que pasa al vencer la order.
- Cuerpo y estados de reembolsos y contracargos reales, y que `paid_amount` sea el importe cobrado.
- Que `user_id` sea el User ID de la cuenta que cobra, y las preguntas de la seccion anterior.
- La campanita del personal todavia no muestra `PAYMENT_ALERT` (frontend); las alertas quedan guardadas.

## Pagador de prueba (solo Sandbox, opcional)

La referencia de Orders marca `payer.email` como obligatorio en Checkout Pro. `MERCADOPAGO_PAYER_EMAIL_TEST` permite
informar un email `@testuser.com`; vacia, no se envia nada, y en produccion no se envia nunca. Un valor de otro dominio
impide crear orders en Sandbox. Es la causa probable, **sin comprobar**, del error "Una de las partes con la que intentas
hacer el pago es de prueba". Produccion queda pendiente: habria que decidir si se envia el email del cliente.

Sobre la firma: el codigo de los SDK de PHP, Go, Ruby y .NET tampoco pasa `data.id` a minusculas, aunque tres de ellos lo
afirman en sus comentarios. La validacion no se modifico; el diagnostico en el log respondera con el proximo aviso real.

### Compra Sandbox del 2026-12-10: causa del rechazo comprobada

Dos avisos reales (14:05:04), capturados en el proxy y comparados sin conexion, coinciden con `data.id` **en minusculas** y
no con el valor tal como llega; el simulador del panel usa el valor tal como llega. El pago en Mercado Pago quedo
`processed/accredited` por $15.000 en 1 cuota, con `MERCADOPAGO_PAYER_EMAIL_TEST` configurado. Localmente el pedido quedo
pendiente porque la validacion todavia no admite el formato en minusculas.

Corregido y verificado el mismo dia: en Sandbox se admite tambien `data.id` en minusculas (misma clave y tolerancia). El
reintento real de las 14:26 se autentico en ese formato, respondio 200 y el pedido quedo `PAID`, con un solo descuento de
stock y sin correos. **Produccion sigue sin admitirlo**: comprobar su formato antes de activarla.

## Sandbox permanente en desarrollo (activado el 2026-12-10)

- `.env`: `MERCADOPAGO_ENABLED=true`, `MERCADOPAGO_MODE=test`, `MERCADOPAGO_APPLICATION_ID_TEST`, sin variables
  `_PRODUCTION`. `MAIL_ENABLED=false` mientras se prueba.
- Frontend: `mercadoPagoEnabled: true` solo en `environment.ts`; `environment.production.ts` queda en `false`.
- En cada sesion: iniciar Caddy y el tunel. Si la direccion `trycloudflare.com` cambio, actualizarla en el panel (modo
  Prueba, evento Order) y en `MERCADOPAGO_RETURN_URL`, y reiniciar el backend.
- Si un aviso no llega, la conciliacion revisa las orders abiertas cada 5 minutos.
- Para pagar: ventana de incognito, comprador de prueba, tarjeta de prueba con titular `APRO`.
