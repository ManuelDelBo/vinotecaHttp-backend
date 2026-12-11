# Carrito de invitado y transferencia a la cuenta (VHT-46)

Una persona puede armar su carrito **sin iniciar sesión**. Al ingresar como cliente, sus productos pasan al
carrito de su cuenta. Finalizar la compra sigue exigiendo sesión de cliente.

## Qué cambia

| Lugar | Cambio |
|---|---|
| Frontend | El carrito de invitado vive en `localStorage` (`vinoteca.guestCart.v1`): solo variante y cantidad, nunca precios. Sobrevive a recargas y navegación y se comparte entre pestañas del mismo navegador. |
| Backend | `POST /api/carts/guest/preview` (público, solo consulta) y `POST /api/carts/merge` (solo clientes, idempotente). |
| Base de datos | Una tabla nueva, `cart_transfers` (`db/manual/etapa5`). No modifica ningún dato existente. |

## Endpoints

### `POST /api/carts/guest/preview` (sin sesión)

Cuerpo: `{ "items": [{ "productVariantId": "uuid", "quantity": 2 }] }`. Devuelve el carrito con **precios y
disponibilidad actuales** (misma regla que el carrito de la cuenta: oferta > mayorista > minorista; variante o
producto inactivo, sin stock, stock insuficiente) y `unknownVariantIds` con las variantes que ya no existen.
**No guarda nada**: no escribe en ninguna tabla (hay una prueba que lo verifica).

### `POST /api/carts/merge` (cliente)

```json
{ "transferId": "uuid", "strategy": "COMBINE | REPLACE", "onUnavailable": "FAIL | SKIP", "items": [ ... ] }
```

- **COMBINE** suma las cantidades de las variantes repetidas (cuenta + invitado) y **valida el stock con el
  total**. **REPLACE** deja el carrito de la cuenta solo con lo del invitado.
- **Atómico** (`onUnavailable` ausente o `FAIL`): si alguna línea no se puede transferir, no se cambia nada y se
  responde `409` con `code = CART_TRANSFER_UNAVAILABLE_ITEMS` y la lista `problems` (variante, motivo, cantidad
  pedida, stock disponible, mensaje). Nunca se recorta una cantidad en silencio.
- `SKIP` solo lo envía el frontend cuando la persona autoriza explícitamente «pasar solo los disponibles». Si no
  quedara ninguna línea transferible, también responde `409` (no se vacía el carrito de la cuenta).
- Motivos (`reason`): `VARIANT_INACTIVE`, `PRODUCT_INACTIVE`, `OUT_OF_STOCK`, `INSUFFICIENT_STOCK`, `NOT_FOUND`,
  `QUANTITY_LIMIT`.

### Límites validados en el backend

Máximo **50 líneas** distintas y **999 unidades por línea** (también para la suma cuenta + invitado); cantidad
entera ≥ 1; sin variantes repetidas en la solicitud; `transferId` con formato UUID. Se aplican en la vista previa
y en la transferencia, sin confiar en el cliente.

## Idempotencia (sin duplicar productos)

Cada intento lleva un `transferId` (UUID generado por el frontend). La tabla `cart_transfers` guarda una fila por
transferencia aplicada (`user_id`, `transfer_id`, `strategy`, `request_hash`, líneas transferidas y omitidas).

1. Una sola transacción: se bloquea la fila del usuario (`SELECT … FOR UPDATE`; cubre también al cliente sin
   carrito todavía) y el carrito.
2. Se consulta `(user_id, transfer_id)`:
   - **mismo `transferId` y mismo contenido** → no se suma nada; se devuelve el carrito actual con
     `replayed = true`;
   - **mismo `transferId` con otro contenido** (otra estrategia, política o cantidades) → `409`.
3. Si no existe, se aplica el cambio y se inserta la fila **en la misma transacción**.
4. La clave única `(user_id, transfer_id)` es la última defensa ante dos transacciones simultáneas.
5. Como es una tabla, el control **sobrevive a reinicios del backend**.

Una transferencia rechazada (`409` por productos no disponibles) **no se registra**, así que se puede reintentar
después de ajustar.

## Frontend

- `GuestCartStore`: líneas en `localStorage`, validadas al leer (se descarta lo dañado o inválido, se suman las
  repetidas, se aplican los topes) y sincronizadas entre pestañas (evento `storage`).
- `CartService` atiende a invitados y clientes con la misma interfaz (agregar, cambiar, quitar, vaciar), así que el
  contador del header y el aviso «Ir al carrito» funcionan igual. Contador = total de **unidades**.
- `/cart` es pública (el personal de gestión es redirigido). `/checkout` sigue protegido: un invitado va al login y
  vuelve; el checkout espera a que termine cualquier transferencia en curso antes de leer el carrito.
- `GuestCartTransfer` se dispara al iniciar sesión de cliente (login, confirmación de correo, restablecimiento de
  contraseña):
  - cuenta sin productos → transferencia directa con aviso;
  - cuenta con productos → diálogo **Combinar / Reemplazar / Conservar el carrito de mi cuenta** (o «Decidir más
    tarde»);
  - productos no transferibles → diálogo con el motivo de cada uno: ajustar, quitar, **pasar solo los
    disponibles** (autorización explícita) o decidir más tarde.
- El carrito de invitado se borra **únicamente después de que el backend confirma** la transferencia (o cuando la
  persona elige conservar el de su cuenta). Ante un error de red queda intacto, y el reintento reutiliza el mismo
  `transferId` mientras el contenido no cambie.

## Registro de una cuenta nueva

El registro **no inicia sesión**: la sesión empieza al confirmar el correo. El carrito de invitado queda guardado
en el navegador y se transfiere cuando la persona confirma su correo **desde ese mismo navegador**. Las pantallas
de registro y «revisá tu correo» lo avisan. Si confirma desde otro dispositivo, esa transferencia no ocurre (el
carrito de invitado sigue en el navegador original).

## Pruebas

- Backend: `GuestCartIntegrationTest` (MySQL real, base exclusiva de tests): vista previa pública y de solo
  consulta, límites, `401` sin sesión (transferencia y checkout), combinar con suma y validación de stock total,
  reemplazar, atomicidad, `SKIP`, idempotencia (mismo contenido, otro contenido, por cuenta, simultáneo, persistida
  en la tabla) y reintento tras ajustar.
- Frontend: `guest-cart.store`, `cart.service.guest`, `guest-cart-transfer`, diálogo de transferencia, guards, página
  del carrito (invitado y pendiente de transferir), detalle de producto, header, registro y «revisá tu correo».
- Esquema: `scripts/verify-schema.ps1` incluye la etapa 5 (control negativo sin la tabla, `V5_01`/`V5_99`, sin
  cambios en datos existentes, rollback `V5_90` y reaplicación).

## Despliegue

`db/manual/etapa5` (`V5_01`, `V5_99`, rollback `V5_90`) se aplica **antes** de desplegar esta versión: la aplicación
arranca con `ddl-auto=validate` y no inicia sin `cart_transfers`. Requiere un backup verificado. Verificado el
2026-12-11 en solo lectura: la tabla `cart_transfers` **existe** en la base de desarrollo; la fecha de aplicación no está registrada aquí.
