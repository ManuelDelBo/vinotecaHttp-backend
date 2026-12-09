# Mercado Pago Checkout Pro con Orders API (Sandbox)

Proyecto academico: **solo pruebas, sin dinero real**. Esta etapa unicamente crea orders. Todavia no hay webhooks,
confirmacion de pagos, anulacion ni conciliacion, y el frontend muestra «Proximamente»: **no habilitarlo para clientes**.

## Variables

| Variable | Para que |
|---|---|
| `MERCADOPAGO_ENABLED` | `false` por defecto |
| `MERCADOPAGO_MODE` | solo `test`; otro valor lo deja no disponible |
| `MERCADOPAGO_ACCESS_TOKEN_TEST` | token de la cuenta de prueba, solo en el backend |
| `MERCADOPAGO_WEBHOOK_SECRET_TEST` | se usara con los webhooks |
| `MERCADOPAGO_COLLECTOR_ID` | User ID numerico de la cuenta de prueba que cobra |
| `MERCADOPAGO_RETURN_URL` | URL https publica de retorno |

La URL de avisos no es una variable: con Orders API se configura en el panel de Mercado Pago.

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
