# Guía final: instalación, configuración, ejecución y operación

Cubre el backend (`corralon-api-utn`) y, en lo necesario, el frontend (`vinoteca-api`, repositorio aparte, con su propio README). Estado verificado contra el código el 2026-12-11. Los nombres `corralon-*` son heredados del nombre original del repositorio. La base de desarrollo es `vinoteca_bd`; `corralon_db` es su nombre anterior y se conserva como respaldo.

## Índice

1. [Requisitos](#1-requisitos)
2. [Instalación](#2-instalación)
3. [Configuración](#3-configuración)
4. [Base de datos](#4-base-de-datos)
5. [Ejecución](#5-ejecución)
6. [Pruebas](#6-pruebas)
7. [Producción](#7-producción)
8. [Estado y pendientes](#8-estado-y-pendientes)
9. [Solución de problemas](#9-solución-de-problemas)

---

## 1. Requisitos

| Componente | Versión | Para qué |
|---|---|---|
| JDK | 21 o superior | Compilar y ejecutar el backend |
| Maven | 3.9+ (o el que trae IntelliJ) | Build y pruebas. **No uses `./mvnw`:** al repositorio le falta la carpeta `.mvn/wrapper` |
| MySQL | 8.0 | Base de la aplicación y, aparte, la de pruebas de integración |
| Node.js y npm | los que pide Angular 22 | Frontend |
| PowerShell | 5.1+ (Windows) | Scripts de `scripts/` |
| Docker | opcional | `compose.yaml` levanta MySQL y MailHog para desarrollo y, con el perfil `app`, el backend y la web; las pruebas **no** lo usan |

También hace falta una cuenta de **Cloudinary** (gratuita alcanza): las imágenes no se guardan en disco.

## 2. Instalación

```powershell
# Backend
git clone <repositorio-backend> vinotecaHttp-backend
cd vinotecaHttp-backend
copy .env.example .env      # completar valores (ver sección 3)

# Frontend
git clone <repositorio-frontend> vinotecaHttp-frontend   # al lado del backend: Docker lo busca ahí
cd vinotecaHttp-frontend
npm install
```

Con Docker, `docker compose up -d mysql mailhog` levanta MySQL (en `localhost:3307`) y MailHog (SMTP en `1025`, bandeja en `http://localhost:8025`). Los servicios `app` (backend) y `web` (Angular servido por Caddy) solo se levantan con `docker compose --profile app up`.

**Tienda completa en Docker.** La única entrada es <http://localhost:8088>: Caddy sirve Angular y reenvía `/api/*` al backend, que corre con perfil `prod` y `FORWARD_HEADERS_STRATEGY=native`. El frontend pide rutas relativas (`/api/...`), sin URL del backend configurada. El correo está deshabilitado. Hay que entrar por `localhost`: por `127.0.0.1:8088` las páginas cargan, pero las escrituras (como iniciar sesión) dan 403 porque ese origen no está autorizado. La dirección pública se cambia con `DOCKER_PUBLIC_URL` y Mercado Pago (solo Sandbox) se enciende con `DOCKER_MERCADOPAGO_ENABLED=true`, que obliga a reconstruir la web. **Atención:** ese perfil usa la base y la cuenta de Cloudinary del `.env`; no levantarlo mientras la API corre desde el IDE, porque serían dos backends sobre la misma base.

**Puertos y credenciales de Docker.** MySQL (`3307`) y MailHog (`1025` y `8025`) se publican solo en `127.0.0.1`: IntelliJ y Workbench llegan, otros equipos de la red no. Dentro de Compose, `app` usa la red interna (`mysql:3306`). `compose.yaml` exige `DB_PASSWORD` y `MYSQL_ROOT_PASSWORD` en el `.env`: sin ellas se detiene en vez de crear una base con `root`/`password`. Ese valor solo se aplica al crear el volumen; uno existente conserva las suyas. Por usuarios: MySQL ejecuta `mysqld` como `mysql`, MailHog como `mailhog` y la imagen de la app como `app`, ninguno como root.

**Desde IntelliJ.** El proyecto incluye `spring-boot-docker-compose`: al arrancar la API con el IDE o `mvn spring-boot:run`, Spring Boot ejecuta `docker compose up` sobre `compose.yaml` (levanta `mysql` y `mailhog`, no `app`, que es de un perfil) y usa ese MySQL para la conexión. Al detener la API, detiene esos contenedores sin borrar el volumen. Con Docker apagado la API no arranca por esto. Para usar un MySQL propio habría que desactivarlo con `spring.docker.compose.enabled=false`; no se cambió.

## 3. Configuración

Las variables se leen del `.env` de la raíz del backend (ignorado por Git, cargado por `application.yaml` con `spring.config.import`) o del entorno. `.env.example` es la plantilla: **no subas valores reales ni los pegues en documentos**. Las que no tienen valor por defecto son obligatorias.

### Base, seguridad y servidor

| Variable | Descripción | Por defecto |
|---|---|---|
| `DB_HOST`, `DB_PORT`, `DB_NAME` | Dirección y nombre de la base | `localhost`, `3306`, `vinoteca_bd` |
| `DB_USER`, `DB_PASSWORD` | Credenciales de la base | `user`, `password` (cambiarlas) |
| `MYSQL_ROOT_PASSWORD` | Solo para `docker compose` | — |
| `JWT_SECRET` | Clave de firma de los tokens (larga, aleatoria, distinta en cada entorno) | **requerida** |
| `JWT_EXPIRATION` | Vida del token en ms (`3600000` = 1 h) | **requerida** |
| `SPRING_PROFILES_ACTIVE` | `prod` desactiva Swagger/OpenAPI | vacío = desarrollo |
| `APP_CORS_ALLOWED_ORIGINS` | Orígenes del frontend, separados por coma | `http://localhost:4200` |
| `APP_FRONTEND_URL` | URL base del frontend (enlaces de los correos) | `http://localhost:4200` |
| `APP_BASE_URL` | URL pública de la API | `http://localhost:8080` |
| `FORWARD_HEADERS_STRATEGY` | `native` solo detrás de un proxy inverso de confianza (Docker ya lo fija) | `none` |

El servidor escucha en el puerto **8081**.

### Imágenes (Cloudinary, obligatorio)

| Variable | Descripción | Por defecto |
|---|---|---|
| `CLOUDINARY_CLOUD_NAME`, `CLOUDINARY_API_KEY`, `CLOUDINARY_API_SECRET` | Credenciales (Cloudinary → Dashboard → API Keys) | **requeridas** |
| `CLOUDINARY_FOLDER` | Carpeta raíz; una distinta por cada base (`vinoteca-dev` en desarrollo) | `vinoteca` |
| `CLOUDINARY_TIMEOUT_SECONDS`, `PENDING_DELETION_RETRY_ENABLED` | Tiempo máximo por llamada; reintento de eliminaciones pendientes | `30`, `true` |

Detalle: [imagenes-cloudinary.md](imagenes-cloudinary.md).

### Correo

| Variable | Descripción | Por defecto |
|---|---|---|
| `MAIL_ENABLED` | Activa el envío. **Con `false` no sale ningún correo** | `false` |
| `MAIL_HOST`, `MAIL_PORT` | SMTP: Brevo `smtp-relay.brevo.com:587` o MailHog `localhost:1025` | `localhost`, `1025` |
| `MAIL_USERNAME`, `MAIL_PASSWORD` | Credenciales SMTP (con usuario: autenticación y STARTTLS) | vacías |
| `MAIL_FROM`, `MAIL_FROM_NAME` | Remitente (verificado en el proveedor) y nombre visible | —, `Vinoteca` |
| `MAIL_AUTH`, `MAIL_STARTTLS` | Solo para forzar el comportamiento automático | vacías |
| `MAIL_PROMOTIONS_ENABLED` | Avisos masivos de promociones (bloqueados) | `false` |
| `PASSWORD_RECOVERY_ENABLED`, `PASSWORD_RECOVERY_MAX_PER_HOUR` | Recuperación de contraseña (requiere `MAIL_ENABLED=true`); pedidos por hora por cuenta | `false`, `3` |

Brevo o MailHog se eligen solo con estas variables: [configuracion-correo.md](configuracion-correo.md), [recuperacion-contrasena.md](recuperacion-contrasena.md).

### Mercado Pago (solo Sandbox)

Apagado por defecto. Con `MERCADOPAGO_ENABLED=true` y `MERCADOPAGO_MODE=test`, el backend usa las variables con sufijo `_TEST`:

| Variable | Descripción |
|---|---|
| `MERCADOPAGO_ENABLED`, `MERCADOPAGO_MODE` | Interruptor (`false`) y entorno (`test` o `production`; cualquier otro valor lo deja no disponible) |
| `MERCADOPAGO_ACCESS_TOKEN_TEST` | Token de la aplicación de prueba. Solo en el backend |
| `MERCADOPAGO_WEBHOOK_SECRET_TEST` | Clave secreta de los webhooks, del panel de la aplicación. Sin ella el webhook no procesa nada |
| `MERCADOPAGO_COLLECTOR_ID_TEST` | User ID numérico de la cuenta de prueba que cobra |
| `MERCADOPAGO_APPLICATION_ID_TEST` | Opcional: rechaza orders de otra aplicación |
| `MERCADOPAGO_RETURN_URL_TEST` | URL **https pública** a la que vuelve el comprador; debe terminar en la ruta del frontend `/pagos/mercadopago/retorno` |
| `MERCADOPAGO_PAYER_EMAIL_TEST` | Opcional: un correo `@testuser.com` como pagador de prueba |

En modo `test` siguen valiendo, como alternativa, los nombres sin sufijo `MERCADOPAGO_COLLECTOR_ID` y `MERCADOPAGO_RETURN_URL`. Las variables `*_PRODUCTION` existen pero deben quedar vacías: **este proyecto no cobra dinero real**. La URL de los webhooks no es una variable: se configura en el panel de Mercado Pago (modo Prueba, evento *Order*) y debe llegar a `POST /api/payments/mercadopago/webhook`. En local, eso exige una URL pública (por ejemplo, un túnel); si el aviso no llega, la conciliación cada 5 minutos revisa las orders abiertas. Detalle y diagnóstico: [configuracion-mercadopago.md](configuracion-mercadopago.md).

### Otras

| Variable | Descripción | Por defecto |
|---|---|---|
| `GEOAPIFY_API_KEY` | Búsqueda de direcciones. Opcional ([geocodificacion.md](geocodificacion.md)) | vacía |
| `ORDER_EXPIRATION_ENABLED` (`…_INTERVAL_MS`, `…_INITIAL_DELAY_MS`) | Proceso que vence pedidos | `true` (60000 ms) |
| `INVENTORY_SNAPSHOTS_ENABLED` (`…_RETRY_MS`) | Captura diaria del inventario | `true` (900000 ms) |

**Reglas fijas del negocio** (están en el código, no se configuran): los pedidos vencen a los 60 minutos (24 horas desde la creación si se elige transferencia); máximo 2 pedidos pendientes por cliente; 5 intentos de login fallidos en 15 minutos bloquean el par usuario+IP.

### Frontend

La URL del backend sale de `src/environments/`. En desarrollo, `environment.ts` usa `apiUrl: 'http://localhost:8081'`. En producción y en Docker (`environment.production.ts`, `environment.docker.ts` y `environment.docker-sandbox.ts`) `apiUrl` va **vacía**: el frontend pide rutas relativas `/api/...` al mismo origen que lo sirve, detrás de un proxy, y **no se configura ninguna URL absoluta del backend**.

## 4. Base de datos

La aplicación **no crea ni modifica el esquema** (`ddl-auto=validate`): si la base no coincide con las entidades, no arranca. El esquema se administra con los scripts de `db/manual/`, en orden por etapa y siempre con respaldo previo. El orden, el estado de cada etapa, los entornos, el respaldo y la restauración están en [base-de-datos.md](base-de-datos.md).

Para verificar los scripts y las entidades en una base descartable (etapas 2 a 12):

```powershell
.\scripts\it-db.ps1 start
.\scripts\verify-schema.ps1
```

## 5. Ejecución

**Backend**, desde IntelliJ (ejecutar `VinotecaApplication` con el directorio de trabajo en la raíz del repositorio) o desde Maven:

```powershell
mvn spring-boot:run          # http://localhost:8081
```

Swagger UI (solo desarrollo): `http://localhost:8081/swagger-ui.html`. Con `SPRING_PROFILES_ACTIVE=prod` no existe.

**Frontend:**

```powershell
cd vinoteca-api
npx ng serve                 # http://localhost:4200
```

**Primer ingreso.** Al arrancar, `SecurityDataInitializer` carga los permisos y los roles; **no crea ningún usuario administrador**. Un cliente se registra desde la aplicación (y debe confirmar su correo); el primer administrador hay que asignarlo directamente en la base. Ese procedimiento no está automatizado ni documentado aquí.

## 6. Pruebas

### Backend sin base de datos

```powershell
mvn test
```

Corre las pruebas unitarias, de controladores y de configuración. No necesita MySQL. Excluye `integration/`, `schemacheck/` y `smoke/` (esta última es una prueba manual de correo real, `scripts/mail-smoke.ps1`).

### Integración y concurrencia (MySQL exclusivo)

Usan una instancia MySQL **independiente** de tu base de desarrollo (`127.0.0.1:3316`, esquema `corralon_it_test`, usuario `corralon_it`; contraseña fuera del repositorio):

```powershell
.\scripts\it-db.ps1 start
.\scripts\it-db.ps1 maven -B -ntp verify -Pintegration
.\scripts\it-db.ps1 stop
```

Las pruebas **fallan** (no se saltean) si la base no está disponible y se niegan a conectarse a cualquier otra. Cómo crear la instancia desde cero: [pruebas-integracion.md](pruebas-integracion.md).

### Frontend

```powershell
cd vinotecaHttp-frontend
npx ng test --watch=false    # Vitest
npx ng build                 # compila y valida; avisa si se superan los presupuestos de tamaño
```

### Estado de las pruebas (2026-12-11)

- Frontend: 2180 pruebas, todas pasan.
- Backend (`mvn test`): 710 pruebas unitarias, todas aprobadas (2026-12-11). La que fallaba, `PaymentServiceTest.pay_neverApproves_theOrderStaysPending`, no preparaba los datos de cobro por transferencia que `pay` exige; se corrigió el test, no el código.

## 7. Producción

No hay un despliegue de producción documentado ni verificado, y Mercado Pago está limitado a Sandbox. Si se despliega, como mínimo:

1. `SPRING_PROFILES_ACTIVE=prod` (la imagen del `Dockerfile` ya lo trae): desactiva Swagger y OpenAPI.
2. `JWT_SECRET` propio, largo y aleatorio; nunca el de desarrollo.
3. `APP_CORS_ALLOWED_ORIGINS` con la URL real del frontend, sin comodines.
4. Detrás de un proxy inverso: `FORWARD_HEADERS_STRATEGY=native`, que solo cree las cabeceras que llegan desde direcciones privadas. Sin proxy, dejar `none`: de lo contrario cualquiera podría falsificar `X-Forwarded-For` y esquivar el límite de intentos.
5. Aplicar el esquema con los scripts, con respaldo previo ([base-de-datos.md](base-de-datos.md)).
6. Servir todo por HTTPS.
7. Frontend: compilar con `ng build` y servirlo detrás de un proxy que reenvíe `/api/*` al backend en el mismo origen (como el `Caddyfile` del repositorio del frontend); `apiUrl` queda vacía.
8. Credenciales de Cloudinary y un `CLOUDINARY_FOLDER` propios del entorno, y respaldar las imágenes junto con la base.
9. Mercado Pago, solo si se decide habilitarlo: seguir [«Pasar a producción»](configuracion-mercadopago.md#pasar-a-produccion) y resolver antes lo que ese documento deja pendiente.

El servicio `app` de `compose.yaml` toma `APP_CORS_ALLOWED_ORIGINS` de `DOCKER_PUBLIC_URL`, fija `FORWARD_HEADERS_STRATEGY=native` y recibe las variables `MERCADOPAGO_*_TEST`. El modo de Mercado Pago queda fijo en `test` y no se pasan las variables `*_PRODUCTION`: ese Compose no puede cobrar de verdad.

## 8. Estado y pendientes

**Implementado** (resumen; el detalle está en el [README](../README.md)): autenticación con verificación de correo y recuperación de contraseña, catálogo con variantes e imágenes, stock y costos, promociones y campañas, carrito (también de invitado), checkout, pedidos, pagos por transferencia y por Mercado Pago (Sandbox), comprobante PDF, notificaciones internas y por correo, estadísticas y gestión interna por permisos.

**Pendiente o limitado:**

- **Mercado Pago:** falta decidir y validar el paso a producción; hay una contradicción documentada sobre las credenciales de prueba ([configuracion-mercadopago.md](configuracion-mercadopago.md)); la campanita del personal todavía no muestra los avisos `PAYMENT_ALERT` (quedan guardados).
- **Recuperación de contraseña:** implementada y apagada por defecto; falta la prueba manual de punta a punta con un servidor de correo.
- **Seguridad de sesión:** cambiar la contraseña no cierra otras sesiones; el token vive en `localStorage`; no hay refresh token; el límite de intentos de login está en memoria (se reinicia con la aplicación y no se comparte entre instancias).
- **Ofertas por correo:** el envío masivo de promociones está bloqueado (`MAIL_PROMOTIONS_ENABLED=false`). El módulo `offer` anterior sigue en el backend y no lo usa el frontend.
- **Instalación:** no hay un instalador único de la base desde cero; falta la carpeta `.mvn/wrapper` (por eso no funciona `mvnw`); no hay procedimiento para crear el primer administrador.
- **Docker:** el servicio `app` de `compose.yaml` es una alternativa sin verificar en esta revisión.
- **Nombres heredados:** el paquete `com.utn.corralon`, el `artifactId` `corralon` y los contenedores `corralon-*` conservan el nombre original a propósito; renombrarlos es una tarea aparte con su propio plan.

Los trabajos terminados (migración a Cloudinary, retiro del almacenamiento local, pendientes del Sprint 2) se conservan en [`historico/`](historico).

## 9. Solución de problemas

| Síntoma | Causa probable |
|---|---|
| `./mvnw` falla con «No such file … maven-wrapper.properties» | Falta `.mvn/wrapper`: usá `mvn` |
| La API no arranca con `Schema-validation: missing column …` | Faltan scripts de `db/manual` ([base-de-datos.md](base-de-datos.md)) |
| La API no arranca con «Faltan las credenciales de Cloudinary» | Definir las variables `CLOUDINARY_*` que nombra el aviso |
| `Could not resolve placeholder 'JWT_SECRET'` | Falta `JWT_SECRET` o `JWT_EXPIRATION` en el `.env` (o el directorio de trabajo no es la raíz del repositorio) |
| Subir una imagen responde 502 | Cloudinary no está disponible o las credenciales son incorrectas |
| El navegador bloquea las peticiones (CORS) | `APP_CORS_ALLOWED_ORIGINS` no incluye la URL del frontend |
| Al volver de Mercado Pago aparece «No se encontró una página web» | `MERCADOPAGO_RETURN_URL_TEST` no termina en `/pagos/mercadopago/retorno` |
| El pago de Mercado Pago se aprueba pero el pedido tarda en pasar a pagado | El webhook no llegó (URL pública caída o cambiada); la conciliación lo resuelve en unos minutos |
| No llegan correos | `MAIL_ENABLED=false` (valor por defecto) o remitente no verificado en el proveedor |
| PowerShell dice que «la ejecución de scripts está deshabilitada» | Política de ejecución de Windows. Ejecutá el script así: `powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\it-db.ps1 status` (o `Set-ExecutionPolicy -Scope Process Bypass` en esa ventana) |
| Las pruebas de integración fallan con «La base exclusiva… no está disponible» | Instancia apagada: `.\scripts\it-db.ps1 start` |
| Las pruebas se niegan a conectarse | `IT_DB_URL` apunta a un puerto 3306/3307, a un host no local o a un esquema sin `_test` |
| `/swagger-ui.html` devuelve 404 | Es lo esperado con `SPRING_PROFILES_ACTIVE=prod` |
