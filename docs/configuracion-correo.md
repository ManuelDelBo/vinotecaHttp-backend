# Configuración del servicio de correo

El backend envía correos transaccionales por **SMTP**. Se elige el servidor solo con variables de entorno: **Brevo** para correos reales y **MailHog** para desarrollo local. No hay credenciales en el código ni en archivos versionados.

## Índice

1. [Variables de entorno](#1-variables-de-entorno)
2. [Elegir Brevo o MailHog](#2-elegir-brevo-o-mailhog)
3. [Cómo se cargan las variables](#3-cómo-se-cargan-las-variables)
4. [Brevo: puesta en marcha](#4-brevo-puesta-en-marcha)
5. [Remitente y dominio propio](#5-remitente-y-dominio-propio)
6. [Qué correos se envían y cuándo](#6-qué-correos-se-envían-y-cuándo)
7. [Seguridad y logs](#7-seguridad-y-logs)
8. [Diseño de los correos](#8-diseño-de-los-correos)
9. [Pruebas](#9-pruebas)
10. [Despliegue](#10-despliegue)
11. [Solución de problemas](#11-solución-de-problemas)
12. [Pendiente](#12-pendiente)

---

## 1. Variables de entorno

| Variable | Descripción | Por defecto |
|---|---|---|
| `MAIL_ENABLED` | Interruptor general. Con `false` no se envía nada. | **`false`** |
| `MAIL_HOST` | Servidor SMTP | `localhost` |
| `MAIL_PORT` | Puerto SMTP | `1025` |
| `MAIL_USERNAME` | Usuario SMTP (vacío en MailHog) | vacío |
| `MAIL_PASSWORD` | Contraseña / clave SMTP. **Solo por entorno.** | vacío |
| `MAIL_FROM` | Dirección del remitente. Obligatoria si el correo está activo y debe estar **verificada en el proveedor**. | vacío |
| `MAIL_FROM_NAME` | Nombre visible del remitente | `Vinoteca` |
| `MAIL_AUTH` | Fuerza autenticación (`true`/`false`). Vacío = automático. | vacío |
| `MAIL_STARTTLS` | Fuerza STARTTLS (`true`/`false`). Vacío = automático. | vacío |
| `MAIL_PROMOTIONS_ENABLED` | Habilita los avisos masivos de promociones. | **`false`** |
| `APP_FRONTEND_URL` | URL base del frontend; los botones de los correos apuntan acá. | `http://localhost:4200` |

**Modo automático.** Si `MAIL_USERNAME` está definido, se usa autenticación y STARTTLS obligatorio (Brevo). Sin usuario, no se usa ninguna de las dos (MailHog). `MAIL_AUTH` y `MAIL_STARTTLS` solo hacen falta para forzar otro comportamiento. Los tiempos de espera son fijos: 5 s de conexión, 10 s de lectura y 10 s de escritura.

## 2. Elegir Brevo o MailHog

Se cambia solo el bloque del `.env`; el código no se toca.

**Brevo (correos reales)**

```env
MAIL_ENABLED=true
MAIL_HOST=smtp-relay.brevo.com
MAIL_PORT=587
MAIL_USERNAME=<login SMTP de Brevo>
MAIL_PASSWORD=<clave SMTP de Brevo>
MAIL_FROM=<remitente verificado en Brevo>
MAIL_FROM_NAME=Vinoteca
```

**MailHog (local, no envía nada afuera)**

```env
MAIL_ENABLED=true
MAIL_HOST=localhost
MAIL_PORT=1025
MAIL_FROM=tienda@vinoteca.local
MAIL_FROM_NAME=Vinoteca
```

La bandeja de MailHog se ve en <http://localhost:8025>. El servicio `mailhog` de `compose.yaml` sirve al backend que corre en el equipo (IDE o Maven), con `MAIL_HOST=localhost`.

**Backend en Docker (perfil `app`):** el correo está **deshabilitado** y el `.env` no lo cambia (`compose.yaml` fija `MAIL_ENABLED=false` y la recuperación de contraseña apagada). Su configuración se abordará en la etapa correspondiente.

**Sin correo:** `MAIL_ENABLED=false` (o no definirla). La aplicación arranca igual y solo registra «correo omitido».

## 3. Cómo se cargan las variables

| Dónde corre | Cómo llegan las variables |
|---|---|
| IDE / `./mvnw spring-boot:run` | `application.yaml` importa el `.env` de la carpeta de trabajo (`spring.config.import`). Las variables del sistema tienen prioridad sobre el archivo. |
| `docker compose --profile app up` | El contenedor `app` recibe valores fijos de `compose.yaml` con el correo deshabilitado: las variables `MAIL_*` del `.env` no se aplican (salvo `MAIL_FROM_NAME`). |
| Producción | Variables de entorno o gestor de secretos del servidor. No se despliega el `.env`. |

Correspondencia de nombres (sin duplicados):

| `.env` / Compose | `application.yaml` |
|---|---|
| `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD` | `spring.mail.host/port/username/password` |
| `MAIL_ENABLED`, `MAIL_FROM`, `MAIL_FROM_NAME`, `MAIL_AUTH`, `MAIL_STARTTLS`, `MAIL_PROMOTIONS_ENABLED` | `app.mail.*` |
| `APP_FRONTEND_URL` | `app.frontend-url` |

**Validación al arrancar.** Con `MAIL_ENABLED=true`, la aplicación **no arranca** y explica el motivo si falta `MAIL_FROM` o no es una dirección válida (por ejemplo `mi_correo_verificado`), falta `MAIL_HOST`, hay usuario sin contraseña, o —en el perfil `prod`— se pidió enviar credenciales sin STARTTLS. Al arrancar bien registra una línea como:

```
Correo electronico ACTIVADO: servidor=smtp-relay.brevo.com:587, autenticacion=si, seguridad=STARTTLS obligatorio, remitente=Vinoteca <t***@gmail.com>
```

(sin contraseña y con la dirección enmascarada).

## 4. Brevo: puesta en marcha

1. En Brevo: **SMTP y API → SMTP**. Ahí están el servidor (`smtp-relay.brevo.com`), el puerto (587), el **login SMTP** (algo como `xxxx@smtp-brevo.com`, distinto del correo de la cuenta) y la **clave SMTP** (se genera ahí; no es la contraseña de la cuenta ni una clave de API).
2. En **Remitentes, dominios e IP**: agregar y **verificar** la dirección que se usará en `MAIL_FROM`. Brevo rechaza o no entrega los correos de remitentes sin verificar.
3. Cargar las variables (sección 2) y poner `MAIL_ENABLED=true`.
4. Plan gratuito: [300 envíos por día](https://help.brevo.com/hc/en-us/articles/208580669), compartidos con campañas. El estado de cada envío se ve en Brevo → Transaccional → Registros.

## 5. Remitente y dominio propio

Mientras no haya dominio propio, `MAIL_FROM` es una dirección existente y verificada en Brevo, con el nombre visible «Vinoteca». **No se usa una dirección `no-reply@…` que no exista.**

**Advertencia de entregabilidad.** Si esa dirección es de un servicio gratuito (por ejemplo `@gmail.com`), no se puede autenticar ese dominio en Brevo: los proveedores de correo pueden mandar los mensajes a spam o rechazarlos, porque el dominio del remitente no coincide con quien firma el envío. Sirve para pruebas, no para producción.

**Cuando haya dominio propio:**

1. Crear un remitente profesional, por ejemplo `no-reply@su-dominio.com`, y ponerlo en `MAIL_FROM`.
2. En Brevo, **autenticar el dominio**: agregar en el DNS el registro de verificación y la clave **DKIM** que da Brevo.
3. Publicar **SPF** incluyendo a Brevo y una política **DMARC** (`_dmarc.su-dominio.com`, empezar con `p=none` y endurecer a `quarantine` cuando los informes estén limpios).
4. Probar con el verificador de Brevo y con un correo real, revisando los encabezados `Authentication-Results`.

## 6. Qué correos se envían y cuándo

Todos están en español y salen **después de confirmar la transacción** (sección 7). Cada evento envía un solo correo:

| Evento | Correo | Quién lo dispara |
|---|---|---|
| Registro público de un cliente | **Verificación de correo** (hace también de bienvenida; no se envía otra) | `UserService.register` |
| Cambio de correo de un cliente | **Confirmación del correo nuevo** (va a la dirección nueva) | `UserService.updateProfile` / `update` |
| Pedido de reenvío o recuperación de una cuenta pendiente | Verificación de correo | `EmailVerificationService` |
| Alta de un usuario por un administrador | Bienvenida | `UserService.create` |
| Cambio de contraseña (propia o por reseteo administrativo) | Contraseña cambiada | `UserService`, `PasswordService` |
| Checkout: el pedido se crea (queda `PENDING_PAYMENT`) | **Pedido recibido**, con fecha límite de pago | `OrderService.createFromCart` |
| El pago se acredita (`PAID`, solo en `PaymentService`) | **Compra confirmada** | `PaymentService.pay` → `IEmailService.sendPurchaseConfirmationEmail` |
| El pedido se cancela (cliente, tienda, vencimiento o pago rechazado) | Pedido cancelado, con el motivo | `OrderLifecycleService` |
| Activación de una oferta | Promoción — **bloqueada** (`MAIL_PROMOTIONS_ENABLED=false`) | `OfferService` |

Sobre duplicados y falsas confirmaciones:

- «Compra confirmada» sale **solo** cuando el pago pasó a `PAID`; un pedido recién creado nunca recibe ese correo (hay prueba que lo verifica).
- Repetir un checkout con la misma `Idempotency-Key` devuelve el pedido original y **no** envía otro correo.
- Un pago rechazado cancela el pedido y envía «cancelado», no «confirmado».
- Un checkout que falla (carrito vacío, sin stock) revierte la operación y **no envía nada**.

### Correo de compra confirmada

Método propio: `IEmailService.sendPurchaseConfirmationEmail(to, name, order, paidAt)` (ya no se usa el aviso genérico de estado para `PAID`).

- **Cuándo:** una sola vez, cuando `PaymentService.pay` deja el pedido en `PAID` y confirma la transacción (`AfterCommitEmailService`). Si algo falla antes del commit, no sale nada.
- **Un solo correo:** el pago se hace con el pedido bloqueado y exige `PENDING_PAYMENT`; un segundo pago (repetido o simultáneo) responde error y no envía otro correo.
- **Datos:** solo los guardados. Destinatario y nombre: el cliente del pedido en la base. Items, nombres, cantidades, precios unitarios, subtotales, total, tipo de entrega y dirección: el pedido guardado (las capturas hechas al comprar). **Fecha de compra: la fecha de aprobación del pago** (`payments.created_at`; la simulación aprueba en el mismo instante en que registra el pago). El frontend solo envía el id del pedido y el medio de pago.
- **Contenido:** saludo, «¡Compra confirmada!», número de pedido, fecha de compra, tabla con producto, cantidad, precio unitario y subtotal por línea, **Subtotal** y **Total** (hoy iguales: el pedido no tiene costo de envío ni descuentos), entrega («Retiro en el local» o «Envío a domicilio» con la dirección), botón «Ver mi pedido» y agradecimiento. HTML responsive con la identidad de la tienda (colores, Georgia, modo oscuro) y versión de texto plano con el mismo contenido (`mail/compra-confirmada.html` y `.txt`, fragmento `purchaseSummary` de `_layout.html`).
- **Errores de SMTP:** se registran (tipo, destinatario enmascarado y causa) y **no** revierten ni modifican la compra ni el pago.
- **Sin destinatario:** si el email está vacío, el envío se omite con un aviso en el log y sin error.
- **`MAIL_ENABLED=false`:** no se arma ni se envía nada.
- **Limitación:** no hay registro persistente de envíos ni reintentos. Si la aplicación se cae entre el commit y el envío, o la cola de correos (100) se llena, el correo se pierde (nunca se duplica).

## 7. Seguridad y logs

- **Después del commit:** los correos se registran para enviarse recién cuando la transacción se confirma (`AfterCommitEmailService`). Si la operación se revierte, no sale ningún correo.
- **Fallos de envío:** se registran con el tipo de correo, el destinatario enmascarado y la causa; **no** revierten la operación (ya estaba confirmada). Los envíos son asíncronos y no bloquean la petición.
- **Cola de correos:** acotada (100). Si se llena, el correo se descarta y se registra; nunca falla la operación de negocio.
- **Logs:** solo tipo de correo, destinatario enmascarado (`a***@gmail.com`) y resultado. Nunca contraseñas, enlaces, cuerpos ni datos del pedido.
- **Credenciales:** solo por variables de entorno. `.env` está en `.gitignore` y nunca estuvo versionado. `.env.example` no tiene valores reales.
- **Contenido:** los datos del usuario (nombre, productos, motivo) se escapan en el HTML; un nombre con etiquetas no se interpreta.
- **Pruebas:** nunca envían correo real, aunque el `.env` local tenga Brevo (las pruebas de base de datos fijan `app.mail.enabled=false`).
- Cada mensaje lleva `Auto-Submitted: auto-generated`.

## 8. Diseño de los correos

Las plantillas (`src/main/resources/mail/`, una versión `.html` y otra `.txt` por correo) siguen la identidad del frontend, con los valores de `styles.css` escritos en línea (los clientes de correo no entienden variables CSS):

| Elemento | Valor |
|---|---|
| Marca | «Vinoteca **HTTP**» en Georgia 700, «HTTP» en `#673451` |
| Fondo / tarjeta / borde | `#f6f1e9` / `#fffdf9` / `#e4d9cf` (radio 18 px) |
| Texto / secundario | `#282127` / `#71666c` |
| Botón | `#673451`, texto blanco, radio 9 px, 14 px / 600 |
| Detalle | línea dorada `#c5a77b` bajo la marca y sobre el total |
| Modo oscuro | `#1c171c`, `#292229`, `#f7f0ea`, `#a36e91` (donde el cliente lo soporta) |
| Pie | «Los mejores vinos de LATAM.» |

Maquetado con tablas, estilos en línea y ancho máximo de 600 px que se adapta a móviles; versión de texto plano alternativa; sin imágenes remotas. Una diferencia deliberada: el frontend usa Inter, pero los correos usan `Arial/Helvetica/Segoe UI`, porque las fuentes web no son confiables en los clientes de correo.

Cada plantilla se revisó visualmente en ancho móvil (375 px) y de escritorio, en modo claro y oscuro. **No se probó** en Outlook de escritorio ni en Apple Mail.

## 9. Pruebas

| Prueba | Qué comprueba | Cómo correrla |
|---|---|---|
| `MailSetupTest` | Validación al arrancar, modo automático (Brevo/MailHog), producción | `./mvnw test` |
| `EmailTemplateRendererTest` | Español, escape, enlaces, aspecto, cada correo | `./mvnw test` |
| `AfterCommitEmailServiceTest` | Commit envía; rollback no; fallo posterior no revierte | `./mvnw test` |
| `EmailServiceSmtpTest` | Envío SMTP real contra un servidor en memoria (GreenMail): remitente, tildes, texto+HTML, autenticación, fallos, logs sin secretos; compra confirmada (contenido, sin destinatario, desactivado, servidor caído) | `./mvnw test` |
| `PurchaseConfirmationEmailIntegrationTest` | Compra y pago por HTTP con la cadena real de correo hacia GreenMail: un solo correo, datos guardados, retiro y envío, sin duplicados (pago repetido, simultáneo, checkout repetido), fallo SMTP sin afectar pedido ni pago, correo desactivado | `.\scripts\it-db.ps1 maven verify -Pintegration` |
| `PurchaseRejectedPaymentIntegrationTest` | Un pago rechazado no envía la confirmación (cancela y avisa la cancelación) | ídem |
| `MailMaskingTest` | Enmascarado de direcciones | `./mvnw test` |
| `BrevoSmokeTest` | **Manual**: 3 correos reales con Brevo | `.\scripts\mail-smoke.ps1 -To <correo> -Confirm ENVIAR` |
| `MailHogSmokeTest` | **Manual** y opcional: envía la compra confirmada al MailHog local (1025) y la busca en su API (8025); se saltea si MailHog no está levantado. No sale ningún correo afuera | `./mvnw test -Dtest=MailHogSmokeTest` |

Nada de esto usa Docker ni red externa, salvo las pruebas manuales: la de Brevo (no corre sola) y la de MailHog (solo habla con el contenedor local).

## 10. Despliegue

1. Definir las variables de la sección 1 en el servidor (nunca el `.env` en el repositorio ni en la imagen).
2. `SPRING_PROFILES_ACTIVE=prod`: exige STARTTLS cuando hay usuario SMTP.
3. `APP_FRONTEND_URL` con la URL pública del frontend; si no, los botones apuntan a `localhost`.
4. `MAIL_FROM` verificado en Brevo (y, con dominio propio, dominio autenticado: sección 5).
5. Mantener `MAIL_PROMOTIONS_ENABLED=false` hasta la tarea de ofertas.
6. Rotar la clave SMTP en Brevo si alguna vez se expone, y actualizarla en el entorno.
7. Vigilar el límite diario del plan y los registros transaccionales de Brevo.
8. Los envíos no se reintentan ni se guardan en cola persistente: si Brevo no responde, el correo se pierde (queda registrado en los logs).

## 11. Solución de problemas

| Síntoma | Causa probable |
|---|---|
| La app no arranca: «Configuración de correo inválida: falta MAIL_FROM…» | `MAIL_ENABLED=true` sin remitente válido en `MAIL_FROM` |
| `535 Authentication failed` en los logs | Login o clave SMTP incorrectos (usar los de Brevo → SMTP y API; no la contraseña de la cuenta) |
| El servidor acepta el correo pero no llega | Remitente no verificado en Brevo, o cayó en spam (ver sección 5) |
| `ConnectException` / `SocketTimeoutException` | Host o puerto incorrectos, o el puerto 587 bloqueado por la red |
| No llega nada y el log dice «Correo omitido (desactivado)» | `MAIL_ENABLED` no está en `true` |
| El backend en Docker no envía correos | Es lo esperado: allí el correo está deshabilitado (sección 2) |
| Los botones llevan a `localhost:4200` en producción | Falta `APP_FRONTEND_URL` |

## 12. Pendiente

Quedan fuera de esta tarea, por decisión del proyecto:

- ~~Frontend de la verificación de correo~~: implementado (ver [`verificacion-correo.md`](verificacion-correo.md)).
- **Recuperación de contraseña por correo:** implementada y apagada por defecto; ver [`recuperacion-contrasena.md`](recuperacion-contrasena.md).
- **Ofertas:** definir a qué usuarios, cuándo y bajo qué condiciones se envían los avisos; después, habilitar `MAIL_PROMOTIONS_ENABLED`.
- **Dominio propio** con SPF, DKIM y DMARC (sección 5).
- Reintentos o cola persistente de envíos (hoy, un fallo se registra y se pierde).
