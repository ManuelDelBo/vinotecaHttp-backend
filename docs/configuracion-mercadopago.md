# Mercado Pago Checkout Pro con Orders API (Sandbox)

Proyecto academico: **solo pruebas, sin dinero real**. El backend crea orders, recibe webhooks firmados, consulta la
order a Mercado Pago, confirma o rechaza el pago, registra reembolsos y contracargos, concilia y protege el vencimiento.
**Falta la validacion en Sandbox** (ver el final) y el frontend muestra «Proximamente»: **no habilitarlo para clientes**.

## Variables

| Variable | Para que |
|---|---|
| `MERCADOPAGO_ENABLED` | `false` por defecto |
| `MERCADOPAGO_MODE` | solo `test`; otro valor lo deja no disponible |
| `MERCADOPAGO_ACCESS_TOKEN_TEST` | token de la cuenta de prueba, solo en el backend |
| `MERCADOPAGO_WEBHOOK_SECRET_TEST` | clave secreta de los webhooks (panel de la aplicacion). Sin ella el webhook no procesa nada |
| `MERCADOPAGO_COLLECTOR_ID` | User ID numerico de la cuenta de prueba que cobra |
| `MERCADOPAGO_RETURN_URL` | URL https publica de retorno |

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
   con el token de prueba. El contenido del aviso nunca decide nada.
4. Se comprueba que la order es del pedido: referencia externa, importe, moneda ARS y cuenta que cobra
   (`MERCADOPAGO_COLLECTOR_ID`). Si no coincide, no se aplica nada y se alerta (`PAYMENT_ALERT`).
5. Con el pedido bloqueado (el mismo lock que pago, cancelacion y vencimiento):
   - `processed` con un pago `processed` por el importe exacto: `PaymentService.approve` (idempotente; no toca el stock,
     que ya estaba reservado). Si el pedido esta cancelado, vencido o con otro medio, **no se aplica**: se marca la
     transaccion `requires_review` y se alerta al personal para que la devuelva desde el panel.
   - `failed`, `canceled`, `expired`: cae el intento (el pago queda rechazado) y el cliente puede reintentar.
   - `processing`, `action_required` con un pago en curso o un estado desconocido: no cambia nada; el pedido y su stock
     se conservan. A las 48 horas en proceso se alerta una sola vez.
   - Reembolsos y contracargos: se guardan en `mp_adjustments` y se alerta; el pedido y el stock no cambian solos.
   - Una respuesta mas vieja (`last_updated_date`) que la ya guardada se ignora.
6. **Vencimiento y cancelacion**: antes de cancelar un pedido vencido con una order de Mercado Pago, se consulta. Se
   cancela solo con certeza (order cerrada, o abierta sin ningun intento de pago, que entonces se cancela tambien en
   Mercado Pago con `POST /v1/orders/{id}/cancel`). Con un pago en proceso, un estado no reconocido o sin poder
   consultar, **no se cancela** y se reintenta cada minuto. La cancelacion manual se frena mientras el ultimo estado
   guardado sea «en proceso».
7. **Conciliacion** (cada 5 minutos, 50 orders por vuelta): vuelve a consultar las orders que pueden cambiar, recupera
   avisos perdidos y cancela en Mercado Pago las orders abiertas de pedidos cancelados, vencidos o reemplazados.

No hay migracion en esta etapa: se usan las tablas de V20. Los avisos con firma invalida **no se guardan** (cualquiera
puede enviarlos).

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
