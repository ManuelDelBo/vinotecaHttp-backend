# Guía final: instalación, configuración, ejecución y pruebas

Esta guía cubre el backend (`corralon-api-utn`) y el frontend (`vinoteca-api`, repositorio aparte).

## Índice

1. [Requisitos](#1-requisitos)
2. [Instalación](#2-instalación)
3. [Configuración](#3-configuración)
4. [Base de datos](#4-base-de-datos)
5. [Ejecución](#5-ejecución)
6. [Pruebas](#6-pruebas)
7. [Producción](#7-producción)
8. [Funcionalidades pendientes y limitaciones](#8-funcionalidades-pendientes-y-limitaciones)
9. [Solución de problemas](#9-solución-de-problemas)

---

## 1. Requisitos

| Componente | Versión | Para qué |
|---|---|---|
| JDK | 21 o superior | Compilar y ejecutar el backend |
| Maven | 3.9+ (o el `mvnw` incluido) | Build y pruebas |
| MySQL | 8.0 | Base de la aplicación y, aparte, la de pruebas |
| Node.js y npm | los de Angular 22 | Frontend |
| PowerShell | 5.1+ (Windows) | Scripts de `scripts/` |

Docker **no es necesario**: ni para ejecutar ni para probar. (El `compose.yaml` es una alternativa opcional.)

## 2. Instalación

**Backend**

```powershell
git clone <repositorio-backend> corralon-api-utn
cd corralon-api-utn
copy .env.example .env      # completar valores (incluidas las CLOUDINARY_*), ver sección 3
```

**Frontend**

```powershell
git clone <repositorio-frontend> vinoteca-api
cd vinoteca-api
npm install
```

## 3. Configuración

### Backend (`.env` en la raíz o variables de entorno)

| Variable | Descripción | Por defecto |
|---|---|---|
| `DB_HOST`, `DB_PORT`, `DB_NAME` | Dirección y nombre de la base | `localhost`, `3306`, `corralon_db` |
| `DB_USER`, `DB_PASSWORD` | Credenciales de la base | `user`, — |
| `JWT_SECRET` | Clave de firma (larga, aleatoria, distinta por entorno) | **requerida** |
| `JWT_EXPIRATION` | Vida del token en ms | **requerida** (`3600000` = 1 h) |
| `SPRING_PROFILES_ACTIVE` | Perfil. `prod` desactiva Swagger/OpenAPI | vacío = desarrollo |
| `APP_CORS_ALLOWED_ORIGINS` | Orígenes del frontend, separados por coma | `http://localhost:4200` |
| `APP_FRONTEND_URL` | URL base del frontend (botones de los correos) | `http://localhost:4200` |
| `CLOUDINARY_CLOUD_NAME`, `CLOUDINARY_API_KEY`, `CLOUDINARY_API_SECRET` | Almacenamiento de imágenes (ver `docs/imagenes-cloudinary.md`) | **requeridas** |
| `CLOUDINARY_FOLDER` | Carpeta raíz en Cloudinary | `vinoteca` |
| `GEOAPIFY_API_KEY` | Búsqueda de direcciones, opcional (ver `docs/geocodificacion.md`) | vacía |
| `APP_BASE_URL` | URL pública de la API | `http://localhost:8080` |
| `ORDER_EXPIRATION_ENABLED` | Activa el proceso que vence pedidos | `true` |
| `FORWARD_HEADERS_STRATEGY` | `framework` solo detrás de un proxy de confianza | `none` |
| `MAIL_ENABLED` | Activa el envío de correos | `false` |
| `MAIL_HOST`, `MAIL_PORT` | Servidor SMTP: Brevo `smtp-relay.brevo.com:587` o MailHog `localhost:1025` | `localhost`, `1025` |
| `MAIL_USERNAME`, `MAIL_PASSWORD` | Credenciales SMTP (con usuario: autenticación + STARTTLS). Solo por entorno | vacías |
| `MAIL_FROM`, `MAIL_FROM_NAME` | Remitente verificado en el proveedor y nombre visible | —, `Vinoteca` |
| `MAIL_PROMOTIONS_ENABLED` | Avisos masivos de promociones (bloqueados) | `false` |

Detalle de la configuración, de Brevo y MailHog, y los correos que se envían: [`configuracion-correo.md`](configuracion-correo.md).

Reglas fijas del negocio (en el código, no configurables): los pedidos vencen a los 60 minutos; máximo 2 pedidos pendientes por cliente; 5 intentos de login fallidos en 15 minutos bloquean el par usuario+IP.

El pago es **simulado** y se aprueba por defecto. Solo se rechaza con `app.payments.simulation.force-rejection=true` (útil para pruebas manuales).

### Frontend

La URL del backend sale de `src/environments/`:

- `environment.ts` (desarrollo): `apiUrl: 'http://localhost:8081'`.
- `environment.production.ts` (build de producción, reemplaza al anterior): **cambiar `apiUrl` por la URL pública del backend antes de desplegar.**

La recuperación de contraseña se habilita en el backend con `PASSWORD_RECOVERY_ENABLED=true` (apagada por defecto, requiere `MAIL_ENABLED=true`); el frontend lo consulta en `GET /api/auth/password-recovery` y muestra u oculta «¿Olvidaste tu contraseña?». Ver [`recuperacion-contrasena.md`](recuperacion-contrasena.md).

## 4. Base de datos

**La aplicación no crea ni modifica el esquema** (`spring.jpa.hibernate.ddl-auto=validate`). Si la base no coincide con las entidades, no arranca.

El esquema se administra con los scripts de `db/manual/etapa2` (orden y advertencias en su [README](../db/manual/etapa2/README.md)):

```
V2_00 (solo lectura) → backup verificado → V2_01..V2_05 → V2_06A..D (opcionales) → V2_99 (postvalidación)
```

Estado de la verificación (2026-11-17): los scripts se probaron **solo en una base descartable** — línea base reconstruida de las entidades previas a la etapa 2, con datos de ejemplo — y con ellos `ddl-auto=validate` pasa con las entidades actuales; sin ellos, falla. También se probó el rollback `V2_90`. **Ningún script se ejecutó nunca en la base de desarrollo**, y hacerlo requiere autorización explícita y un backup previo.

**Etapa 9 (imágenes en Cloudinary):** `db/manual/etapa9` (`V9_00`, `V9_01`, `V9_02` y sus postvalidaciones) agrega las columnas de Cloudinary y la tabla de eliminaciones pendientes. Se aplica **después** de las etapas 2 a 8 y **antes** de desplegar esta versión; ver su [README](../db/manual/etapa9/README.md).

**Etapa 6 (historial de precios y descuentos en los pedidos):** `db/manual/etapa6` (`V6_01`, `V6_99`, rollback `V6_90`) agrega, de forma aditiva y nulable, el desglose de precios a `order_items` y `orders` (los pedidos históricos quedan en `NULL`) y se aplica **después** de las etapas 2 a 5 y **antes** de desplegar esta versión. Detalle y reglas: [`precios-en-pedidos.md`](precios-en-pedidos.md). Verificada solo en base descartable; pendiente de aplicar en la base de desarrollo.

**Etapa 5 (carrito de invitado, VHT-46):** `db/manual/etapa5` (`V5_01`, `V5_99`, rollback `V5_90`) crea la tabla `cart_transfers` (idempotencia de la transferencia del carrito de invitado) y se aplica **después** de las etapas 2 a 4 y **antes** de desplegar esta versión; no modifica ningún dato existente. Detalle: [`carrito-invitado.md`](carrito-invitado.md). Verificada solo en base descartable; pendiente de aplicar en la base de desarrollo.

**Etapa 4 (fecha de nacimiento):** `db/manual/etapa4` (`V4_01`, `V4_99`, rollback `V4_90`) se aplica **después** de la etapa 3 y asigna a los usuarios existentes una fecha ficticia (hoy menos 18 años); ver [`registro-fecha-nacimiento.md`](registro-fecha-nacimiento.md). Pendiente de aplicar en la base de desarrollo.

**Etapa 3 (verificación de correo):** `db/manual/etapa3` (`V3_01`, `V3_99`, rollback `V3_90`) se aplica **después** de la etapa 2 y marca como verificados a los usuarios existentes. Se verificó solo en la base descartable; no se aplicó en la de desarrollo. Detalle y orden de despliegue: [`verificacion-correo.md`](verificacion-correo.md) y [`../db/manual/etapa3/README.md`](../db/manual/etapa3/README.md).

Repetir la verificación cuando se cambien las entidades o los scripts:

```powershell
.\scripts\it-db.ps1 start
.\scripts\verify-schema.ps1
```

## 5. Ejecución

**Backend**

```powershell
./mvnw spring-boot:run          # http://localhost:8081
```

Swagger UI (solo desarrollo): `http://localhost:8081/swagger-ui.html`. Con `SPRING_PROFILES_ACTIVE=prod` no existe.

**Frontend**

```powershell
cd vinoteca-api
npx ng serve                    # http://localhost:4200
```

Primer ingreso: el rol `ROLE_ADMIN` y sus permisos se cargan al arrancar (`SecurityDataInitializer`). Un administrador inicial se crea directamente en la base (la aplicación no trae uno por defecto).

## 6. Pruebas

### Backend sin base de datos

```powershell
./mvnw test
```

Corre las pruebas unitarias, de controladores y de configuración. No necesita MySQL.

### Integración y concurrencia (MySQL exclusivo)

Usan una instancia MySQL **independiente** de tu base de desarrollo:

| | |
|---|---|
| Dirección | `127.0.0.1:3316` |
| Esquema / usuario | `corralon_it_test` / `corralon_it` (permisos solo sobre ese esquema) |
| Carpeta | `%USERPROFILE%\mysql-it` (datos, `my.ini`, contraseñas) |

```powershell
.\scripts\it-db.ps1 start
.\scripts\it-db.ps1 maven -B -ntp verify -Pintegration
.\scripts\it-db.ps1 stop
```

Las pruebas **fallan** (no se saltean) si la base no está disponible, y se niegan a conectarse a cualquier base que no sea `127.0.0.1`, que use los puertos 3306 o 3307, o cuyo esquema no termine en `_test`. Más detalle y la forma de crear la instancia desde cero: [`pruebas-integracion.md`](pruebas-integracion.md).

### Verificación del esquema SQL

```powershell
.\scripts\verify-schema.ps1
```

Recrea `corralon_it_schema_test`, carga la línea base, comprueba que `validate` falla, aplica los scripts V2, comprueba que `validate` pasa, prueba el rollback y reaplica.

### Frontend

```powershell
cd vinoteca-api
npx ng test --watch=false       # Vitest
npx ng build                    # compila y valida; avisa si el bundle supera el presupuesto
```

## 7. Producción

1. Definir `SPRING_PROFILES_ACTIVE=prod` (la imagen del `Dockerfile` ya lo trae). Desactiva Swagger y OpenAPI.
2. `JWT_SECRET` propio, largo y aleatorio. Nunca el de desarrollo.
3. `APP_CORS_ALLOWED_ORIGINS` con la URL real del frontend (sin comodines).
4. Detrás de un proxy inverso (Nginx, balanceador): `FORWARD_HEADERS_STRATEGY=framework`. Sin proxy, dejar `none`: de lo contrario cualquiera podría falsificar `X-Forwarded-For` y esquivar el límite de intentos.
5. Aplicar el esquema con los scripts V2, con backup previo y autorización (sección 4).
6. Servir todo por HTTPS.
7. Frontend: editar `src/environments/environment.production.ts` y compilar con `ng build`.
8. Definir las credenciales de Cloudinary y un `CLOUDINARY_FOLDER` propio del entorno, y respaldar las imágenes junto con la base.

## 8. Funcionalidades pendientes y limitaciones

Pendiente por decisión del proyecto (ver [`pendientes-notificaciones.md`](pendientes-notificaciones.md)):

- Notificaciones internas. (El correo, la verificación de correo y la recuperación de contraseña ya están implementados; esta última se activa con `PASSWORD_RECOVERY_ENABLED`.)
- **Frontend de la verificación de correo** (pantalla «revisá tu correo», página `/verify-email`, login con `EMAIL_NOT_VERIFIED`, perfil): pendiente. Ver [`verificacion-correo.md`](verificacion-correo.md#pendiente-en-angular).
- Ofertas, precios promocionales y pasarelas de pago reales.
- Paginación de listados, menú de Pagos en gestión, límite de reintentos de pago.

Limitaciones conocidas:

- Cambiar la contraseña no cierra otras sesiones; el token vive en `localStorage`; sin refresh token.
- El límite de intentos de login está en memoria: se reinicia con la aplicación y no se comparte entre instancias.
- Las pantallas vacías (`dashboard`, `notification-list`, ofertas, `stock-movement-form`, `user-detail`) se conservan sin ruta para futuras etapas.
- Hay una carpeta `vinoteca-http/` (repositorio Git anidado, vacío de código) en el frontend que no forma parte del proyecto.

## 9. Solución de problemas

| Síntoma | Causa probable |
|---|---|
| La API no arranca con `Schema-validation: missing column ...` | Faltan aplicar scripts de `db/manual` (sección 4) |
| La API no arranca con «Faltan las credenciales de Cloudinary» | Definir las variables `CLOUDINARY_*` que nombra el aviso |
| Subir una imagen responde 502 | Cloudinary no está disponible o las credenciales son incorrectas |
| `Could not resolve placeholder 'JWT_SECRET'` | Falta definir `JWT_SECRET` o `JWT_EXPIRATION` en `.env` |
| El navegador bloquea las peticiones (CORS) | `APP_CORS_ALLOWED_ORIGINS` no incluye la URL del frontend |
| Las pruebas de integración fallan con «La base exclusiva… no está disponible» | Instancia apagada: `.\scripts\it-db.ps1 start` |
| Las pruebas se niegan a conectarse | `IT_DB_URL` apunta a un puerto 3306/3307, a un host no local o a un esquema sin `_test` |
| `/swagger-ui.html` devuelve 404 | Es lo esperado con `SPRING_PROFILES_ACTIVE=prod` |
