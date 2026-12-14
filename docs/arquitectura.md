# Arquitectura del backend

Guía para entender cómo está construido el backend y continuar su desarrollo. Para instalar y ejecutar, ver la [guía final](guia-final.md); para el modelo de datos, [base-de-datos.md](base-de-datos.md). Todo lo descrito se verificó leyendo el código el 2026-12-11.

## Visión general

Aplicación monolítica Spring Boot 4 (Java 21), con API REST bajo `/api`, sin sesión de servidor (JWT sin estado) y persistencia en MySQL mediante JPA. El esquema lo administran scripts SQL manuales: Hibernate solo **valida** (`ddl-auto=validate`).

```
Frontend Angular ──HTTP/JSON + JWT──▶ Controller ──▶ Service ──▶ Repository ──▶ MySQL
                                          │            │
                                       DTO (entrada    ├──▶ Cloudinary (imágenes)
                                       y salida)       ├──▶ Mercado Pago (Sandbox)
                                                       ├──▶ Geoapify (direcciones)
                                                       └──▶ SMTP (Brevo / MailHog)
```

## Organización del código

Raíz: `src/main/java/com/utn/corralon/` (el nombre del paquete es heredado del nombre original del repositorio).

| Paquete | Contenido |
|---|---|
| `config/` | `OpenApiConfig` (Swagger), `ModelMapperConfig`, `AppTime` (zona horaria de negocio), `AsyncConfig`, paginación |
| `exception/` | Excepciones de negocio y `GlobalExceptionHandler`, que las traduce a respuestas HTTP |
| `validation/` | Validadores propios de Bean Validation |
| `features/<área>/` | Una carpeta por funcionalidad |

### Funcionalidades (`features/`)

| Carpeta | Responsabilidad |
|---|---|
| `auth` | Login, registro, JWT, roles y permisos, bloqueo por intentos, recuperación de contraseña, `SecurityConfig` |
| `user`, `emailVerification` | Cuentas, perfil, verificación de correo, limpieza de registros abandonados |
| `address`, `geocoding` | Direcciones del cliente y búsqueda asistida (Geoapify) |
| `product`, `productVariant`, `productImage`, `category`, `brand`, `supplier` | Catálogo y su administración |
| `catalog` | Lecturas públicas del catálogo y más vendidos |
| `stockMovement`, `stockSettings`, `inventorySnapshot`, `cost` | Stock, umbral de stock bajo, captura diaria del inventario y costo promedio ponderado |
| `pricing`, `promotion`, `campaign`, `offer`, `offer_product` | Motor de precios, promociones, campañas. `offer` es el módulo anterior de ofertas: sigue en el backend, pero el frontend no lo usa |
| `cart`, `cart_item`, `order`, `orderItem` | Carrito (de cuenta y de invitado), checkout, pedidos, vencimiento, comprobante PDF |
| `payment` | Pagos, transferencias, revisión del personal, `payment/mercadopago` |
| `notifications` | Correo transaccional (plantillas) y avisos internos |
| `stats` | Estadísticas operativas y financieras |
| `imageStorage` | Cloudinary, eliminaciones pendientes y herramienta de verificación de imágenes |

### Capas dentro de cada funcionalidad

Cada carpeta usa las capas que necesita (no todas tienen todas):

- **`controller`**: expone los endpoints, valida la entrada (`@Valid`), declara el permiso con `@PreAuthorize` y delega. No contiene reglas de negocio.
- **`service`**: reglas de negocio y transacciones (`@Transactional`). Las interfaces (`IOrderService`, `ICartService`, …) se usan donde hay más de una implementación o para aislar las pruebas.
- **`repository`**: interfaces Spring Data JPA; los bloqueos pesimistas (`PESSIMISTIC_WRITE`) viven aquí, en pedidos, carritos, variantes, productos y usuarios.
- **`entity`**: entidades JPA. **No salen por la API.**
- **`dto`**: objetos de entrada y salida. Los de entrada llevan las validaciones.
- **`mapper`**: conversión entidad ↔ DTO con ModelMapper o a mano.

Los identificadores que ve el cliente son UUID (`externalId`); el `id` numérico es interno.

## Seguridad y autenticación

Configuración en `features/auth/SecurityConfig`.

1. `POST /api/auth/login` valida credenciales (BCrypt) y devuelve un **JWT** firmado con `JWT_SECRET`; `JWT_EXPIRATION` define su vida. No hay refresh token.
2. El cliente envía `Authorization: Bearer <token>`. `JwtAuthenticationFilter` extrae el usuario del token.
3. **El token solo identifica al usuario.** `RequestAuthenticationService` vuelve a leer de la base, en cada petición, si la cuenta está habilitada, si verificó su correo y qué rol y permisos tiene. Deshabilitar una cuenta o cambiarle el rol surte efecto de inmediato, sin esperar a que venza el token.
4. La autorización es por **permisos** (`Permits`, p. ej. `PRODUCT_CREATE`, `ORDER_READ_ALL`): cada endpoint declara `@PreAuthorize("hasAuthority('…')")`. Los roles (`ROLE_ADMIN`, `ROLE_EMPLOYEE`, `ROLE_CUSTOMER`, `ROLE_GUEST`) son solo agrupaciones de permisos, cargadas al arrancar por `SecurityDataInitializer`, que crea los permisos que faltan y **reemplaza** el conjunto de permisos de cada rol en cada arranque (un permiso asignado a mano a un rol se pierde). Al agregar un permiso nuevo hay que sumarlo a `Permits` y a la lista del rol que corresponda, y, como la columna es un ENUM de MySQL, agregarlo con un script SQL (ver [base-de-datos.md](base-de-datos.md)).
5. Rutas públicas (`permitAll`): `/api/auth/**`, Swagger, `POST /api/carts/guest/preview`, `POST /api/payments/mercadopago/webhook` (lo protege su firma), `GET /actuator/health/readiness` (estado para Docker, sin detalles; el resto de `/actuator` está cerrado) y los `GET` del catálogo. Todo lo demás exige sesión.
6. La sesión es `STATELESS`, el CSRF está desactivado (no hay cookies de sesión) y CORS solo admite los orígenes de `APP_CORS_ALLOWED_ORIGINS`.
7. Defensas adicionales: bloqueo de 5 intentos fallidos en 15 minutos por usuario e IP (`LoginAttemptService`, en memoria), límites por hora en recuperación y verificación, y respuestas que no revelan si una cuenta existe. Con proxy inverso hay que definir `FORWARD_HEADERS_STRATEGY=native` para que el límite use la IP real: solo se creen las cabeceras que llegan desde direcciones privadas. En Docker ya lo fija `compose.yaml`.

## Manejo de errores

`GlobalExceptionHandler` convierte las excepciones de `exception/` y las de Spring en respuestas con código HTTP y mensaje estable: 400 (datos), 401, 403, 404, 409 (regla de negocio, duplicado, stock), 429, 502 (almacenamiento de imágenes) y 503 (proveedor externo no disponible). El detalle de los errores inesperados va al log, nunca a la respuesta.

## Flujo de compra

```
Carrito ──checkout──▶ Pedido PENDING_PAYMENT ──pago confirmado──▶ PAID
                          │  stock descontado (SALE)
                          └──cancelación o vencimiento──▶ CANCELLED, stock devuelto (CANCELLATION)
```

1. **Carrito.** Un cliente tiene un carrito en su cuenta. Sin sesión, el frontend guarda un carrito de invitado en el navegador, consulta precios con `POST /api/carts/guest/preview` y lo fusiona al ingresar con `POST /api/carts/merge` (idempotente; tabla `cart_transfers`). Ver [carrito-invitado.md](carrito-invitado.md).
2. **Checkout** (`POST /api/carts/checkout`, encabezado `Idempotency-Key` obligatorio). En **una transacción**, con bloqueos pesimistas (primero la revalidación de la clave de idempotencia y el límite de pendientes, y luego las variantes en un orden fijo): valida disponibilidad, recalcula los precios con `PricingEngine` y rechaza el pedido si el total esperado por el cliente cambió, congela el desglose de precios y de costos en el pedido, descuenta el stock registrando movimientos `SALE`, vacía el carrito y fija `expires_at`. Repetir la misma clave y los mismos parámetros devuelve el mismo pedido; la misma clave con otros parámetros es un error. Máximo 2 pedidos pendientes por cliente.
3. **Plazo.** El pedido vence a los 60 minutos. Elegir transferencia lo extiende a 24 horas contadas desde su creación y nunca lo acorta. `OrderExpirationScheduler` cancela los vencidos y devuelve el stock una sola vez.
4. **Pago.** `POST /api/payments/pay` solo **registra** el medio elegido y nunca aprueba. Hay dos caminos:
   - **Transferencia:** el cliente consulta los datos de cobro (configurados por un administrador en `transfer_settings`), avisa que transfirió (`/transfer/declare`) o desiste (`/transfer/cancel`). El personal con `PAYMENT_CONFIRM` confirma o rechaza desde `/api/payment-management/**`; cada decisión queda en `payment_reviews`.
   - **Mercado Pago (Sandbox):** `POST /api/payments/order/{id}/mercadopago/checkout` crea una order en Mercado Pago y devuelve la URL de pago. El resultado llega por **webhook firmado** (`/api/payments/mercadopago/webhook`) y por **conciliación periódica**; el contenido del aviso nunca decide nada: siempre se consulta la order a Mercado Pago. Detalle en [configuracion-mercadopago.md](configuracion-mercadopago.md).
5. **Aprobación** (`PaymentService.approve`, idempotente). Bajo el mismo bloqueo del pedido que usan el pago, la cancelación y el vencimiento, pasa el pedido a `PAID` y guarda la fecha de aprobación. **No toca el stock**, que ya estaba reservado.
6. **Avisos.** El cliente recibe una notificación interna al crearse el pedido, al avisar una transferencia, al confirmarse o rechazarse el pago y al cancelarse o vencer el pedido; el personal recibe avisos de pedidos y de pagos (`NotificationType`, `CustomerNotifier`). Además salen tres correos: pedido recibido, compra confirmada y pedido cancelado. Los correos se envían **después del commit** (`AfterCommitEmailService`): si la transacción se revierte no sale ninguno, y un fallo de envío no revierte la operación.
7. **Comprobante.** `GET /api/orders/{id}/receipt` genera un PDF con OpenPDF para el dueño del pedido o para quien tenga `ORDER_READ_ALL`.

## Integraciones externas

| Servicio | Uso | Dónde | Si falta |
|---|---|---|---|
| Cloudinary | Único almacenamiento de imágenes | `imageStorage` | El backend **no arranca** sin las tres credenciales |
| SMTP (Brevo o MailHog) | Correo transaccional | `notifications` | Con `MAIL_ENABLED=false` no se envía nada |
| Mercado Pago | Checkout Pro con Orders API, **solo Sandbox** | `payment/mercadopago` | Apagado por defecto; los pedidos siguen funcionando |
| Geoapify | Búsqueda y geocodificación inversa de direcciones | `geocoding` | Los endpoints responden 503 y las direcciones se cargan a mano |

Todas se aíslan detrás de una interfaz o un cliente propio, con tiempos máximos configurados en `application.yaml`.

## Procesos programados

| Proceso | Frecuencia | Para qué |
|---|---|---|
| `OrderExpirationScheduler` | cada 60 s | Cancela pedidos vencidos y devuelve el stock |
| `MercadoPagoReconciliationScheduler` | cada 5 min | Vuelve a consultar orders abiertas y recupera avisos perdidos |
| `InventorySnapshotScheduler` | 00:00 (Argentina) y reintento | Captura diaria del inventario para las estadísticas |
| `PendingDeletionRetryScheduler` | cada 15 min | Reintenta borrar recursos de Cloudinary que fallaron |
| `EmailVerificationCleanupScheduler`, `AbandonedRegistrationCleanupScheduler` | periódicos | Limpian tokens vencidos y registros nunca confirmados |

Casi todos se pueden apagar con una variable (por ejemplo `ORDER_EXPIRATION_ENABLED`); las pruebas los desactivan.

## Decisiones de diseño relevantes

- **Esquema por scripts, no por Hibernate.** Los cambios de base se revisan, se prueban en una base descartable y se aplican a mano con respaldo; `validate` evita que el código arranque contra un esquema distinto.
- **Concurrencia con bloqueos pesimistas** sobre pedidos y variantes: el stock no queda negativo y un pago, una cancelación y un vencimiento simultáneos no se pisan.
- **Precios congelados en el pedido.** El motor de precios es único y el pedido guarda precios, descuentos, costos y datos del producto al momento de la compra; cambios posteriores del catálogo no alteran el historial.
- **Hora de Argentina.** Las fechas se guardan como hora local de Argentina (`AppTime`), no en UTC. El `NOW()` de MySQL no es la hora del negocio.
- **Bajas lógicas.** Casi nada se borra físicamente.
- **Una sola fuente de verdad para los pagos.** Ningún aviso externo se acepta por su contenido: se verifica la firma y se consulta el estado real al proveedor.
- **Correo como efecto secundario.** Se envía después del commit y no forma parte de la transacción de negocio.

## Cómo agregar una funcionalidad

1. Crear `features/<área>/` con `controller`, `service`, `repository`, `entity`, `dto` y `mapper` según haga falta.
2. Si hay permisos nuevos: `Permits`, `SecurityDataInitializer` y un script SQL para el ENUM.
3. Si hay tablas o columnas nuevas: un script en `db/manual/etapaN/` con prevalidación, postvalidación y reversa, siguiendo el formato de las etapas existentes.
4. Pruebas unitarias en `src/test/java/.../unit` o junto a la funcionalidad, y de integración en `integration/` si hay concurrencia o consultas complejas ([pruebas-integracion.md](pruebas-integracion.md)).
5. Documentar el comportamiento en `docs/`.
