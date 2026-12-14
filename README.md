# Vinoteca HTTP — backend

![Java](https://img.shields.io/badge/Java-21-orange)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.0.10-green)
![MySQL](https://img.shields.io/badge/MySQL-8.0-blue)

API REST de **Vinoteca HTTP**, una tienda online de vinos: catálogo con variantes y stock, carrito, pedidos con plazo de pago, cobro por transferencia o por Mercado Pago (**solo Sandbox**) y una gestión interna para el personal de la vinoteca. Es un proyecto académico de la UTN.

El frontend es una aplicación Angular que vive en otro repositorio, `vinotecaHttp-frontend`. El proyecto de Docker Compose y algunos contenedores conservan el nombre heredado `corralon` (`corralon-api-utn`, `corralon-mysql`): se mantiene para seguir usando el mismo volumen de datos y no es una referencia al negocio.

## Qué resuelve

Una vinoteca necesita vender por internet sin perder el control del stock ni de los cobros. El backend:

- publica el catálogo (productos, variantes por presentación, categorías, marcas, imágenes) a visitantes y clientes;
- reserva el stock al crear el pedido y lo devuelve si el pedido se cancela o vence;
- registra cómo se cobró cada pedido y deja que el personal confirme o rechace las transferencias;
- calcula precios con promociones, mayorista y costos, y ofrece estadísticas operativas y financieras;
- avisa al cliente por correo y por notificaciones internas, y al personal por una campanita de gestión.

## Funcionalidades

Estado verificado contra el código el 2026-12-14. La referencia detallada de cada una está en [`docs/`](docs/README.md).

| Área | Qué hay | Documento |
|---|---|---|
| Autenticación | Registro (mayores de 18), verificación de correo, login con JWT, bloqueo por intentos fallidos, recuperación de contraseña (apagada por defecto) | [verificación](docs/verificacion-correo.md), [recuperación](docs/recuperacion-contrasena.md), [registro](docs/registro-fecha-nacimiento.md) |
| Usuarios y roles | Administradores, empleados y clientes; permisos finos por rol; protección del último administrador | [arquitectura](docs/arquitectura.md#seguridad-y-autenticación) |
| Catálogo | Productos con variantes, imágenes en Cloudinary, categorías, marcas, proveedores, baja lógica | [imágenes](docs/imagenes-cloudinary.md) |
| Stock y costos | Movimientos trazables (`ENTRY`, `SALE`, `CANCELLATION`, `ADJUSTMENT`), costo promedio ponderado, umbral de stock bajo, captura diaria del inventario | [estadísticas](docs/estadisticas.md) |
| Precios | Un único motor de precios (minorista, mayorista, promociones) para carrito, checkout y catálogo | [precios](docs/precios-en-pedidos.md), [campañas y promociones](docs/campanas-y-promociones.md) |
| Carrito y pedidos | Carrito de invitado con vista previa y fusión al ingresar, checkout idempotente, vencimiento, cancelación, comprobante PDF | [carrito de invitado](docs/carrito-invitado.md) |
| Pagos | **Transferencia bancaria** (aviso del cliente y confirmación o rechazo del personal) y **Mercado Pago Checkout Pro en Sandbox**. No hay pago en efectivo | [Mercado Pago](docs/configuracion-mercadopago.md) |
| Notificaciones | Avisos internos para clientes y para el personal; correos transaccionales por SMTP | [correo](docs/configuracion-correo.md) |
| Direcciones | Direcciones con ubicación y búsqueda asistida por Geoapify (opcional) | [geocodificación](docs/geocodificacion.md) |
| Estadísticas | Panel operativo (administradores y empleados) y financiero (solo administradores) | [estadísticas](docs/estadisticas.md) |

Limitaciones y pendientes vigentes: [guía final, sección 8](docs/guia-final.md#8-estado-y-pendientes).

> **Mercado Pago es solo Sandbox.** La configuración de producción existe pero está vacía, y este proyecto no cobra dinero real. No habilitarlo para clientes reales sin completar lo que pide [`docs/configuracion-mercadopago.md`](docs/configuracion-mercadopago.md#pasar-a-produccion).

## Tecnologías

| | |
|---|---|
| Lenguaje y framework | Java 21, Spring Boot 4.0.10 (Web MVC, Data JPA, Security, Validation, Mail) |
| Base de datos | MySQL 8.0; el esquema lo administran scripts SQL, no Hibernate |
| Seguridad | Spring Security, JWT con jjwt 0.13.0, BCrypt |
| Otras bibliotecas | ModelMapper 3.2.8, SpringDoc OpenAPI 3.0.3 (Swagger UI), Thymeleaf (plantillas de correo), OpenPDF 3.0.7 (comprobantes), Lombok |
| Servicios externos | Cloudinary (imágenes, obligatorio), Mercado Pago (Sandbox), Geoapify (opcional), un servidor SMTP (Brevo o MailHog) |
| Pruebas | JUnit 5, Mockito, Spring Test, GreenMail |

## Estructura

```
src/main/java/com/utn/vinoteca/
├── config/        # OpenAPI, ModelMapper, hora de Argentina, ejecución asíncrona, paginación
├── exception/     # excepciones de negocio y GlobalExceptionHandler
├── validation/    # validadores propios
└── features/<área>/   # una carpeta por funcionalidad (controller, service, repository, entity, dto, mapper)
src/main/resources/    # application.yaml, application-prod.yaml, plantillas de correo
src/test/              # unit/, integration/ (MySQL de pruebas), schemacheck/, smoke/
db/manual/etapaN/      # scripts SQL de cada etapa + README con su estado
docs/                  # documentación vigente; docs/historico/ guarda los registros de trabajos terminados
scripts/               # PowerShell: instancia MySQL de pruebas, verificación del esquema, correo, imágenes
```

Cómo se organiza el código y cómo viaja una compra: [`docs/arquitectura.md`](docs/arquitectura.md).

## Puesta en marcha

### Requisitos

- **JDK 21 o superior** (el `pom.xml` declara Java 21).
- **Maven 3.9+** instalado, o el Maven que trae IntelliJ.
- **MySQL 8.0** con una base y un usuario propios. Con Docker, `docker compose up -d mysql mailhog` levanta el MySQL y el MailHog del proyecto (MySQL queda en `localhost:3307`).
- Una cuenta gratuita de **Cloudinary**: sin sus tres credenciales el backend no arranca.

### 1. Configurar el entorno

Copiá el ejemplo y completalo. El `.env` está ignorado por Git: no subas valores reales.

```powershell
copy .env.example .env
```

| Variable | Obligatoria | Para qué |
|---|---|---|
| `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD` | sí | Conexión a MySQL. Por defecto `localhost:3306`, base `vinoteca_bd` (la anterior, `corralon_db`, se conserva como respaldo) |
| `JWT_SECRET`, `JWT_EXPIRATION` | sí | Clave de firma (larga y aleatoria) y vida del token en milisegundos (`3600000` = 1 h) |
| `CLOUDINARY_CLOUD_NAME`, `CLOUDINARY_API_KEY`, `CLOUDINARY_API_SECRET` | sí | Almacenamiento de imágenes. `CLOUDINARY_FOLDER` separa los recursos de cada entorno |
| `APP_CORS_ALLOWED_ORIGINS`, `APP_FRONTEND_URL` | no | Dirección del frontend (`http://localhost:4200` por defecto) |
| `MAIL_*` | no | Correo SMTP. Con `MAIL_ENABLED=false` (por defecto) no se envía nada |
| `PASSWORD_RECOVERY_ENABLED` | no | Recuperación de contraseña; necesita el correo activo |
| `MERCADOPAGO_*` | no | Mercado Pago Sandbox. Apagado por defecto |
| `GEOAPIFY_API_KEY` | no | Búsqueda de direcciones; sin ella se cargan a mano |

Cada variable, sus valores por defecto, la configuración de cada integración y las notas de producción están en la [guía final](docs/guia-final.md#3-configuración). **No pongas credenciales en ningún documento ni en el código.**

### 2. Preparar la base de datos

La aplicación **no crea ni modifica el esquema** (`ddl-auto=validate`): si la base no coincide con las entidades, no arranca. El esquema se arma con los scripts de [`db/manual/`](db/manual); el orden, el estado de cada etapa y los respaldos están en [`docs/base-de-datos.md`](docs/base-de-datos.md). No hay todavía un instalador único desde cero: ver la sección de limitaciones de ese documento.

### 3. Ejecutar

**Desde IntelliJ:** abrí el proyecto como proyecto Maven, ejecutá la clase `VinotecaApplication` y dejá el directorio de trabajo en la raíz del repositorio (ahí se lee el `.env`).

**Desde Maven:**

```powershell
mvn spring-boot:run
```

La API queda en `http://localhost:8081`. En desarrollo, Swagger UI está en `http://localhost:8081/swagger-ui.html` (con `SPRING_PROFILES_ACTIVE=prod` no existe).

Al primer arranque se cargan los permisos y los roles. **No se crea ningún administrador:** hay que asignarlo en la base (pendiente de documentar como procedimiento; ver la guía final).

## Despliegue con Docker

`compose.yaml` levanta la tienda completa: MySQL, el backend (`app`) y el frontend servido por Caddy (`web`). El repositorio `vinotecaHttp-frontend` tiene que estar en la carpeta de al lado. La base tiene que estar preparada antes (paso 2).

```powershell
docker compose --profile app up -d --build
```

La tienda queda en `http://localhost:8088`. No ejecutes a la vez el backend desde IntelliJ: serían dos backends sobre la misma base.

Docker usa sus propias variables del `.env`, para no mezclarse con las de desarrollo:

| Variable | Para qué | Por defecto |
|---|---|---|
| `MYSQL_ROOT_PASSWORD`, `DB_PASSWORD` | Contraseñas de MySQL (obligatorias) | — |
| `DOCKER_PUBLIC_URL` | Dirección pública de la tienda (enlaces de correo y CORS) | `http://localhost:8088` |
| `DOCKER_MAIL_ENABLED` | Correo transaccional | `false` |
| `DOCKER_PASSWORD_RECOVERY_ENABLED` | Recuperación de contraseña | `false` |
| `DOCKER_MAIL_PROMOTIONS_ENABLED` | Correos promocionales | `false` |
| `DOCKER_MERCADOPAGO_ENABLED` | Mercado Pago Sandbox (cambiarla exige reconstruir `web`) | `false` |
| `DOCKER_RESTART_POLICY` | Con `unless-stopped`, la tienda vuelve sola al reiniciar Docker | `on-failure:5` |

Las variables `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD` y `MAIL_FROM` se comparten con el desarrollo.

### Publicación en internet

La tienda se publica en [vinoteca-http.website](https://vinoteca-http.website) desde un equipo propio, con un túnel de Cloudflare (`cloudflared` como servicio de Windows) que apunta a `http://localhost:8088`. El sitio está disponible mientras ese equipo y Docker estén encendidos.

Con `DOCKER_PUBLIC_URL` definida, el inicio de sesión funciona desde esa dirección y no desde `localhost:8088`. El backend no arranca si el correo está activado y la URL pública apunta a `localhost`.

## Pruebas

| Tipo | Comando | Requiere |
|---|---|---|
| Unitarias y de configuración | `mvn test` | nada (sin base de datos) |
| Integración y concurrencia | `.\scripts\it-db.ps1 start` y luego `.\scripts\it-db.ps1 maven -B -ntp verify -Pintegration` | una instancia MySQL **exclusiva** en `127.0.0.1:3316` |
| Verificación del esquema SQL | `.\scripts\verify-schema.ps1` | la misma instancia |

Las pruebas de integración se niegan a usar cualquier otra base (nunca la de desarrollo). Cómo crear esa instancia y qué cubre cada tipo: [`docs/pruebas-integracion.md`](docs/pruebas-integracion.md).

## Roles y permisos

El token JWT lleva el rol y los permisos de la cuenta, y el backend vuelve a validar al usuario en cada petición. Los permisos se cargan al arrancar (`SecurityDataInitializer`).

| Rol | Qué puede hacer |
|---|---|
| Visitante (sin sesión) | Catálogo público, ofertas y campañas vigentes, vista previa del carrito de invitado, registro y login |
| `ROLE_CUSTOMER` | Carrito, checkout, sus pedidos y pagos, sus direcciones, perfil, sus notificaciones |
| `ROLE_EMPLOYEE` | Gestión de catálogo, variantes, stock y costos; campañas y promociones; ver y cancelar pedidos; revisar transferencias; estadísticas operativas (sin importes de rentabilidad) |
| `ROLE_ADMIN` | Todos los permisos: además, usuarios, rentabilidad y estadísticas financieras, modificar los datos de cobro por transferencia y el umbral de stock bajo, y el envío de correo al publicar campañas |

La tabla exacta de permisos por rol está en el código, en [`SecurityDataInitializer`](src/main/java/com/utn/vinoteca/features/auth/SecurityDataInitializer.java). Limitaciones conocidas: cambiar la contraseña no cierra otras sesiones, el token vive en `localStorage` del navegador y no hay refresh token.

## Reglas de negocio clave

- Nunca hay stock negativo; toda variación deja un movimiento.
- El checkout descuenta el stock y crea un pedido `PENDING_PAYMENT` que vence a los **60 minutos**; si el cliente elige transferencia, el plazo se extiende a **24 horas desde la creación**. Al vencer o cancelarse, el stock vuelve una sola vez.
- Máximo **2 pedidos pendientes** por cliente. Un pedido pagado no se cancela desde la tienda.
- Un pedido solo pasa a `PAID` con una confirmación válida: la transferencia la confirma el personal y Mercado Pago, un aviso firmado verificado contra su API. Elegir un medio nunca aprueba un pago.
- Las bajas de catálogo y de cuentas son lógicas. La única eliminación definitiva de cuentas es la que un administrador hace sobre un cliente, confirmando su correo.
- El último administrador activo no puede deshabilitarse ni perder el rol.

## Errores HTTP

| Código | Situación |
|---|---|
| 400 | Datos inválidos o parámetros faltantes |
| 401 | Token ausente, inválido o vencido |
| 403 | Sin permiso, o recurso de otro usuario |
| 404 | Recurso inexistente |
| 409 | Regla de negocio, duplicado o stock insuficiente |
| 429 | Demasiados intentos (login, recuperación, verificación) |
| 500 | Error inesperado (el detalle queda en el log) |
| 502 | Cloudinary no pudo guardar la imagen |

## Documentación

| Para… | Leé |
|---|---|
| Instalar, configurar y operar | [`docs/guia-final.md`](docs/guia-final.md) |
| Entender el código | [`docs/arquitectura.md`](docs/arquitectura.md) |
| Trabajar con la base de datos | [`docs/base-de-datos.md`](docs/base-de-datos.md) |
| Ver todo lo demás, vigente e histórico | [`docs/README.md`](docs/README.md) |

## Licencia

Proyecto académico — UTN (Universidad Tecnológica Nacional).
