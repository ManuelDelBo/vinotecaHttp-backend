# Vinoteca API

![Java](https://img.shields.io/badge/Java-21-orange)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.0.6-green)
![MySQL](https://img.shields.io/badge/MySQL-8.0-blue)

API REST de un ecommerce de vinoteca: catálogo con variantes y stock, carrito, pedidos con vencimiento, pagos simulados y gestión interna por roles. Proyecto académico de la UTN. El frontend (Angular) vive en un repositorio aparte (`vinoteca-api`).

> **Guía completa de instalación, configuración, ejecución y pruebas:** [`docs/guia-final.md`](docs/guia-final.md)

---

## Qué incluye

| Área | Estado |
|---|---|
| Autenticación JWT, roles y permisos (ADMIN, EMPLOYEE, CUSTOMER), límite de intentos de login | Implementado |
| **Verificación de correo**: una cuenta nueva no ingresa hasta confirmar su correo (enlace de un solo uso, 24 h); la verificación activa la cuenta e inicia la sesión — ver [`docs/verificacion-correo.md`](docs/verificacion-correo.md) | Backend implementado; **frontend pendiente** |
| Usuarios: registro, perfil, cambio de contraseña, edición por administradores, protección del último administrador | Implementado |
| Catálogo público, productos con variantes (alta atómica), imágenes, categorías, marcas, proveedores | Implementado |
| Stock con movimientos trazables y control de concurrencia | Implementado |
| Carrito, checkout idempotente, pedidos con vencimiento (60 min) y máximo 2 pendientes por cliente | Implementado |
| Pagos **simulados** (aprobados por defecto) y cancelaciones con devolución de stock | Implementado |
| Correo electrónico por SMTP (Brevo en producción, MailHog en local), en español y enviado **solo después de confirmar la operación**: bienvenida, cambio de contraseña, pedido recibido, compra confirmada y pedido cancelado — ver [`docs/configuracion-correo.md`](docs/configuracion-correo.md) | Implementado (desactivado por defecto) |
| Recuperación de contraseña por email | **Implementada**, apagada por defecto (`PASSWORD_RECOVERY_ENABLED`) — ver [`docs/recuperacion-contrasena.md`](docs/recuperacion-contrasena.md) |
| Verificación de correo | **Implementada** — ver [`docs/verificacion-correo.md`](docs/verificacion-correo.md) |
| Notificaciones internas | **Pendiente** — ver [`docs/pendientes-notificaciones.md`](docs/pendientes-notificaciones.md) |
| Ofertas, precios promocionales, pasarelas de pago reales | **Fuera de alcance** (el backend de ofertas y notificaciones existe, sin frontend) |

---

## Stack

Spring Boot 4.0.6 · Spring Security + JWT (jjwt) · JPA/Hibernate 7 · MySQL 8.0 · ModelMapper · SpringDoc OpenAPI · Lombok · Maven · Java 21 (declarado en `pom.xml`).

---

## Inicio rápido (sin Docker)

Requisitos: **JDK 21 o superior**, **MySQL 8.0** local con una base y un usuario propios, y una cuenta de **Cloudinary** (las imágenes se guardan ahí).

1. Crear el archivo de configuración a partir del ejemplo y completarlo:

   ```bash
   cp .env.example .env
   ```

2. Preparar el esquema de la base. **El esquema no lo crea la aplicación** (`ddl-auto: validate`): se administra con los scripts de `db/manual/`, en orden desde [`etapa2`](db/manual/etapa2/README.md) hasta [`etapa9`](db/manual/etapa9/README.md), que hay que revisar y aprobar antes de ejecutarlos.

   Completar además en el `.env` las tres credenciales `CLOUDINARY_*`: sin ellas la aplicación no arranca.

3. Arrancar:

   ```bash
   ./mvnw spring-boot:run
   ```

   La API queda en `http://localhost:8081`. En desarrollo, la documentación está en `http://localhost:8081/swagger-ui.html`.

También hay un `compose.yaml` (Docker Compose) como alternativa opcional, con MailHog para el correo local; las pruebas **no** lo usan.

**Correo:** por seguridad no se envía nada hasta poner `MAIL_ENABLED=true`. Elegir Brevo o MailHog es cambiar variables del `.env` (hay dos bloques listos en `.env.example`); ver [`docs/configuracion-correo.md`](docs/configuracion-correo.md).

---

## Configuración

Las variables se leen del `.env` de la raíz (ignorado por Git) o del entorno. Tabla completa y notas de producción en la [guía](docs/guia-final.md#3-configuración).

| Variable | Descripción | Por defecto |
|---|---|---|
| `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD` | Conexión a MySQL | `localhost`, `3306`, `corralon_db`, `user`, — |
| `JWT_SECRET` | Clave de firma de los tokens (larga y aleatoria) | **requerida** |
| `JWT_EXPIRATION` | Vida del token en milisegundos | **requerida** (ej. `3600000` = 1 h) |
| `SPRING_PROFILES_ACTIVE` | `prod` desactiva Swagger/OpenAPI | sin perfil = desarrollo |
| `APP_CORS_ALLOWED_ORIGINS` | Orígenes del frontend permitidos | `http://localhost:4200` |
| `APP_FRONTEND_URL` | URL base del frontend (botones de los correos) | `http://localhost:4200` |
| `MAIL_ENABLED` | Activa el envío de correos (**desactivado por defecto**) | `false` |
| `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD` | SMTP: Brevo (`smtp-relay.brevo.com:587`) o MailHog (`localhost:1025`) | `localhost`, `1025` |
| `MAIL_FROM`, `MAIL_FROM_NAME` | Remitente (verificado en el proveedor) y nombre visible | —, `Vinoteca` |
| `FORWARD_HEADERS_STRATEGY` | `framework` si hay un proxy inverso de confianza | `none` |
| `CLOUDINARY_CLOUD_NAME`, `CLOUDINARY_API_KEY`, `CLOUDINARY_API_SECRET` | Almacenamiento de imágenes (único) | **requeridas** |
| `CLOUDINARY_FOLDER` | Carpeta raíz en Cloudinary; una distinta por cada base | `vinoteca` |
| `GEOAPIFY_API_KEY` | Búsqueda de direcciones (opcional): [`docs/geocodificacion.md`](docs/geocodificacion.md) | vacía |

Imágenes, respaldo y recuperación: [`docs/imagenes-cloudinary.md`](docs/imagenes-cloudinary.md).

---

## Pruebas

| Tipo | Comando | Requiere |
|---|---|---|
| Unitarias y de configuración | `./mvnw test` | nada (sin base de datos) |
| Integración y concurrencia | `.\scripts\it-db.ps1 maven -B verify -Pintegration` | instancia MySQL exclusiva de pruebas (`.\scripts\it-db.ps1 start`) |
| Esquema SQL (línea base + scripts V2 a V9 + `validate`) | `.\scripts\verify-schema.ps1` | la misma instancia |

Las pruebas de integración usan una instancia MySQL **independiente** (`127.0.0.1:3316`, esquema `*_test`) y se niegan a conectarse a cualquier otra base. Detalles en [`docs/pruebas-integracion.md`](docs/pruebas-integracion.md).

---

## Autenticación y roles

1. `POST /api/auth/register` (con `birthDate` obligatoria, de una persona de al menos 18 años: ver [`docs/registro-fecha-nacimiento.md`](docs/registro-fecha-nacimiento.md)) crea un cliente (siempre `ROLE_CUSTOMER`) **pendiente de verificación**: no devuelve token ni inicia sesión. El usuario confirma su correo con el enlace que recibe (`POST /api/auth/verify-email`), lo que activa la cuenta y devuelve el token de sesión.
2. `POST /api/auth/login` devuelve el JWT. Cinco intentos fallidos en 15 minutos bloquean temporalmente al par usuario+IP.
3. Se envía como `Authorization: Bearer <token>`. El backend revalida al usuario en cada petición: una cuenta deshabilitada o con permisos cambiados deja de funcionar enseguida.

| Rol | Alcance |
|---|---|
| **Visitante** | Catálogo público (`/api/catalog/**`, búsqueda y detalle de productos) |
| **CUSTOMER** | Carrito, checkout, pedidos propios, pagos, direcciones, perfil |
| **EMPLOYEE** | Gestión de catálogo, variantes, stock y consulta de pedidos |
| **ADMIN** | Todo lo anterior más usuarios y pagos |

**Limitaciones conocidas:** cambiar la contraseña no cierra otras sesiones abiertas; el token vive en `localStorage` del navegador; no hay refresh token (al vencer se vuelve a iniciar sesión).

---

## Endpoints principales

Detalle con esquemas en Swagger UI (solo desarrollo).

| Dominio | Rutas |
|---|---|
| Auth | `POST /api/auth/{register,login,verify-email,resend-verification,forgot-password,reset-password}`, `GET /api/auth/password-recovery` |
| Usuarios | `GET/POST /api/users`, `GET/PUT /api/users/{id}`, `DELETE /api/users/{id}` (baja lógica), `PATCH /api/users/{id}/activate`, `GET/PUT /api/users/me`, `PUT /api/users/me/password`, `POST /api/users/me/email-verification` |
| Catálogo público | `GET /api/catalog/{categories,brands,suppliers,products}`, `GET /api/catalog/products/{id}/variants` |
| Productos | `GET /api/products/search`, `GET /api/products/{id}`, `POST /api/products`, `POST /api/products/with-variants`, `PUT/DELETE /api/products/{id}`, `PATCH /api/products/{id}/activate` |
| Imágenes | `POST/GET /api/products/{id}/images`, `DELETE /{imageId}`, `PATCH /{imageId}/principal`; portada de campaña: `POST/DELETE /api/campaigns/{id}/cover` |
| Variantes y stock | `/api/product-variants/**`, `GET /api/stock-movements/variant/{id}` |
| Categorías, marcas, proveedores | `/api/categories`, `/api/brands`, `/api/suppliers` (CRUD con baja lógica) |
| Carrito | `GET/POST/DELETE /api/carts`, `POST /api/carts/items`, `PATCH/DELETE /api/carts/items/{variantId}`, `POST /api/carts/checkout` (header `Idempotency-Key`; `deliveryType`, `addressId`) |
| Pedidos | `GET /api/orders/user`, `GET /api/orders/user/pending`, `GET /api/orders/{id}`, `POST /api/orders/{id}/cancel`, `GET /api/orders/admin/**` |
| Pagos | `POST /api/payments/pay`, `GET /api/payments/order/{orderId}` |
| Direcciones | `/api/addresses/**` (cada cliente solo ve y modifica las suyas) |
| Geocodificación | `GET /api/geocoding/search`, `GET /api/geocoding/reverse` (con sesión) |

---

## Reglas de negocio clave

- Nunca hay stock negativo; toda variación de stock deja un movimiento (`ENTRY`, `SALE`, `CANCELLATION`, `ADJUSTMENT`).
- El checkout descuenta el stock y crea un pedido `PENDING_PAYMENT` que vence a los **60 minutos**: si no se paga, se cancela y se devuelve el stock una sola vez.
- Máximo **2 pedidos pendientes** por cliente. Un pedido pagado no se puede cancelar.
- El pago simulado se **aprueba por defecto**; solo se rechaza con `app.payments.simulation.force-rejection=true` (pruebas).
- Los datos de las bajas son lógicos: nada se borra físicamente.
- El último administrador activo no puede deshabilitarse ni perder el rol; nadie modifica su propio rol.

---

## Errores

| HTTP | Situación |
|---|---|
| 400 | Datos inválidos, JSON mal formado, parámetro o encabezado faltante |
| 401 | Token ausente, inválido o vencido |
| 403 | Sin permiso, o recurso de otro usuario |
| 404 | Recurso inexistente |
| 409 | Regla de negocio, duplicado o stock insuficiente |
| 429 | Demasiados intentos (login o recuperación) |
| 500 | Error inesperado (mensaje genérico; el detalle va al log) |
| 502 | Cloudinary no pudo guardar la imagen; no se modificó nada |

---

## Estructura

```
src/main/java/com/utn/corralon/
├── config/            # Web, OpenAPI, ModelMapper, async
├── exception/         # Excepciones y GlobalExceptionHandler
├── validation/        # Validadores propios (enteros estrictos, bytes UTF-8)
└── features/<área>/   # controller, dto, entity, mapper, repository, service
db/manual/             # Scripts SQL de esquema por etapa (2 a 9) + línea base reconstruida
docs/                  # Guía final, pruebas de integración, pendientes
scripts/               # it-db.ps1 (instancia de pruebas), verify-schema.ps1, migrate-images.ps1 (verificar imágenes)
```

---

## Licencia

Proyecto académico — UTN (Universidad Tecnológica Nacional).
