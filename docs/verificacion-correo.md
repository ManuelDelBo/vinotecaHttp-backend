# Verificación de correo electrónico

Una cuenta nueva **no puede ingresar hasta confirmar su dirección de correo**. Confirmarla activa la cuenta e inicia la sesión.

> **Estado:** backend y frontend (Angular) implementados y probados; falta la prueba manual de punta a punta. Los scripts SQL existen en la base de desarrollo (verificado el 2026-12-11; ver [Despliegue](#despliegue)).

## Flujo

1. `POST /api/auth/register` crea la cuenta **pendiente** (`users.email_verified_at` nulo). **No devuelve token ni inicia sesión.** Envía un único correo con el botón «Confirmar mi dirección de correo»; la bienvenida llega al confirmar. El correo no muestra la URL como texto: el enlace vive solo en el botón (la versión de texto plano, que solo ven los clientes sin HTML, sí lo incluye porque no tiene botón).
2. El enlace lleva al frontend: `{APP_FRONTEND_URL}/verify-email?token=…`. La página muestra un botón de confirmación (así los escáneres de enlaces de los clientes de correo no gastan el token al abrir la URL).
3. El frontend llama a `POST /api/auth/verify-email {token}`. Si es válido, el backend marca el correo como verificado, activa la cuenta y **devuelve el token de sesión** (`{ "token": "…" }`).
4. El frontend guarda la sesión, muestra «¡Mail confirmado! Tu cuenta ya está activa» y redirige al inicio.

## Reglas

| Tema | Comportamiento |
|---|---|
| Login de una cuenta pendiente | Con la contraseña correcta: `403 {"code":"EMAIL_NOT_VERIFIED","message":…}`; con una incorrecta o una cuenta inexistente: `401` como siempre. El motivo solo se informa a quien conoce la contraseña, así no se revela qué cuentas existen. |
| Token de sesión de una cuenta no verificada | Se rechaza con `401` en cada petición (defensa en profundidad). |
| Token de verificación | Aleatorio de 256 bits, **solo se guarda su hash SHA-256**; vence a las **24 horas**; **un solo uso** (actualización atómica: dos verificaciones simultáneas no pueden gastarlo dos veces); queda atado al usuario y a la dirección. |
| Respuesta ante token inválido, vencido, usado o de una cuenta deshabilitada | `400` con un único mensaje: «El enlace no es válido o ya venció. Pedí uno nuevo.» |
| Verificar una dirección ajena | No es posible: el endpoint no recibe ninguna dirección, solo el secreto que llegó a esa casilla. |
| Usuarios existentes | La migración los marca como verificados: siguen funcionando igual. |
| Enlace de una cuenta que ya confirmó su correo | `409 {"code":"EMAIL_ALREADY_VERIFIED","message":"Tu cuenta ya está confirmada."}`: no consume nada, no cambia el estado, no inicia sesión ni devuelve datos de la cuenta. Solo lo ve quien trae el token (secreto de 256 bits) y solo si la dirección del token es la actual de una cuenta activa y habilitada; en cualquier otro caso (cuenta pendiente con enlace reemplazado, deshabilitada, inexistente) sigue el `400` genérico. |
| Correo de bienvenida | Se envía **al confirmar** el registro (una sola vez: el token es de un solo uso), no al registrarse, y después de confirmar la transacción. Un cambio de correo no envía bienvenida. Las altas de administración siguen enviándola al crear la cuenta. |
| Alta por un administrador (ADMIN o EMPLOYEE) | Nace verificada y recibe solo la bienvenida. |
| Recuperación de contraseña de una cuenta pendiente | Se le envía el correo de verificación en lugar del de recuperación; la respuesta pública es la misma. Una cuenta pendiente no puede cambiar ni restablecer la contraseña. |

## Reenvío y límites

- `POST /api/auth/resend-verification {email}` (público, porque no hay sesión). **Responde siempre lo mismo**, exista o no la cuenta.
- **60 segundos** entre reenvíos y **5 por hora** (por correo + IP): `429` con `Retry-After`. El límite se aplica igual a correos que no existen.
- Tope **por cuenta** de 5 enlaces por hora guardado en la base: el envío se descarta sin avisar (para no revelar nada).
- `POST /api/auth/verify-email`: **10 intentos por IP cada 15 minutos** (`429`).
- Cada enlace nuevo invalida los anteriores.
- **Registro público** (`POST /api/auth/register`, cada registro o reemplazo puede enviar un correo a un tercero): **10 registros por IP por hora** (sumando todos los correos) y **5 por hora por correo** (venga de la IP que venga); `429` con `Retry-After`. Los topes se aplican antes de mirar si la cuenta existe y salen solo de lo que envía el cliente: el `429` es idéntico para un correo registrado y para uno que no lo está. El pedido rechazado no crea cuenta ni envía correo.
- **Reenvío público**: además del límite por correo + IP, **20 reenvíos por IP por hora** sumando todos los correos (evita recorrer una lista de direcciones desde una sola IP).
- Los límites por correo + IP y por IP viven en memoria (se reinician con la aplicación y no se comparten entre instancias); el tope por cuenta está en la base. Se ajustan con `app.email-verification.max-registrations-per-ip-per-hour` y `app.email-verification.max-resends-per-ip-per-hour`.
- La IP es la del socket (`getRemoteAddr`); detrás de un proxy hay que configurar el proxy confiable (ver `application.yaml`) o todos los usuarios compartirían el tope.

## Registro repetido

Registrar el correo de una cuenta que **nunca se verificó** reemplaza sus datos y su contraseña, invalida el enlace anterior y envía uno nuevo (responde `201`, igual que un registro nuevo). Así nadie puede «reservar» el correo de otra persona. Una cuenta **ya verificada nunca se reemplaza**: responde `409`.

## Cambio de correo (la dirección actual sigue vigente)

- `PUT /api/users/me` con un correo distinto: se actualizan nombre y apellido, el correo **no cambia todavía** y se envía un enlace a la **dirección nueva**. La respuesta trae `pendingEmail`. Hasta confirmarla se sigue ingresando con el correo actual.
- Al confirmar (`POST /api/auth/verify-email`): el correo y el usuario de login se reemplazan en una sola transacción (si en el medio otra cuenta tomó esa dirección: `409`, y el enlace sigue vigente), y se devuelve un token de sesión a nombre de la dirección nueva. La sesión anterior deja de servir.
- `POST /api/users/me/email-verification` (con sesión) reenvía el enlace de un cambio pendiente (`409` si no hay uno; mismos límites).
- Cuando un **administrador** cambia el correo de un **cliente verificado**, el cambio queda pendiente igual. Si el cliente está pendiente, el correo se corrige y se pide verificarlo. El del **personal** (ADMIN/EMPLOYEE) se aplica de inmediato.

## Endpoints

| Método y ruta | Quién | Respuesta |
|---|---|---|
| `POST /api/auth/register` (con `birthDate`, ver [`registro-fecha-nacimiento.md`](registro-fecha-nacimiento.md)) | Público | `201` `{…, emailVerificationRequired: true}` (sin token) |
| `POST /api/auth/verify-email` `{token}` | Público | `200` `{token}`; `400`; `409`; `429` |
| `POST /api/auth/resend-verification` `{email}` | Público | `200` (siempre igual); `429` |
| `POST /api/auth/login` | Público | `200`, `401` o `403` con `EMAIL_NOT_VERIFIED` |
| `POST /api/users/me/email-verification` | Con sesión | `204`; `409`; `429` |
| `GET /api/users/me`, `PUT /api/users/me` | Con sesión | incluyen `emailVerified` y, si corresponde, `pendingEmail` |

## Seguridad

- No se registran tokens ni enlaces en los logs (solo el tipo de correo y el destinatario enmascarado). El token real solo existe en el correo y en memoria durante el envío.
- El correo se envía **después de confirmar la transacción**: si el registro se revierte, no sale ningún correo.
- Tabla `email_verification_tokens` con borrado en cascada al borrar el usuario; una tarea limpia los tokens vencidos o usados hace más de 7 días.
- Riesgo residual: el registro y el reenvío están limitados por IP y por correo, pero una red de muchas IPs distintas todavía podría enviar hasta 5 correos por hora a una misma casilla (por registro) o a muchas casillas distintas. El tope por cuenta y la reputación del remitente en Brevo son la defensa final; un CAPTCHA queda como mejora futura. La respuesta `409` del registro ante un correo ya verificado (comportamiento previo) sigue revelando que esa cuenta existe.

## Configuración

Vigencia, intervalos y límites tienen sus valores por defecto en `EmailVerificationProperties` (`app.email-verification.*`), sin variables de entorno nuevas. Los enlaces usan `APP_FRONTEND_URL`: en producción **no puede apuntar a `localhost`** (con el correo activo y el perfil `prod` la aplicación no arranca) y el correo (Brevo) tiene que estar operativo: con `MAIL_ENABLED=false` nadie nuevo podría activar su cuenta.

## Despliegue

1. Backup lógico completo y verificado.
2. Aplicar `db/manual/etapa3/V3_01__email_verification.sql` y luego `V3_99__postvalidacion.sql` (sin `FALTANTE` ni `ERROR`). Marca como verificados a todos los usuarios existentes. `V3_99` se corre justo después de `V3_01` y antes de desplegar: con la aplicación en marcha, un registro nuevo pendiente aparecería como `ERROR`.
3. Recién entonces, desplegar esta versión: arranca con `ddl-auto=validate` y no inicia sin estos objetos.
4. Correo operativo y `APP_FRONTEND_URL` con la URL pública.

Los scripts se verificaron **solo en una base descartable** (`scripts/verify-schema.ps1`: línea base + etapa 2 + etapa 3, control negativo sin etapa 3, backfill, rollback y reaplicación). Estado en la base de desarrollo, verificado el 2026-12-11 en solo lectura: la columna `users.email_verified_at` y la tabla `email_verification_tokens` **existen**; la fecha de aplicación no está registrada aquí.

## Frontend (Angular)

Implementado sin tocar el carrito de invitado ni otras funciones:

- **Registro** (`/register`): ya no inicia sesión; lleva a **`/check-email`** («Revisá tu correo») con la dirección en el estado de la navegación (no en la URL) y una cuenta regresiva de 60 s para «¿No te llegó el correo? Reenviar». Si la página se recarga y se pierde la dirección, se la vuelve a pedir. El `429` del registro muestra el mensaje del backend.
- **`/verify-email?token=…`** (pública, sin `guestOnlyGuard`): muestra el botón «Confirmar mi dirección de correo»; el token se consume solo al apretarlo. Con éxito inicia sesión con el token devuelto, muestra «¡Mail confirmado! Tu cuenta ya está activa» y redirige al inicio. Con un enlace inválido, vencido o usado muestra el mensaje del backend y ofrece pedir uno nuevo.
- **Login**: ante `403 EMAIL_NOT_VERIFIED` explica que falta confirmar el correo y ofrece el reenvío en el mismo lugar (los `429` muestran el mensaje del backend).
- **Perfil**: ya no cierra la sesión al cambiar el correo; muestra el cambio pendiente (`pendingEmail`) con el botón «Reenviar enlace de confirmación» (`POST /api/users/me/email-verification`).
- **Interceptor**: `verify-email` y `resend-verification` son públicos y no llevan el token guardado.
- Cambios de la verificación en `AuthService`: `register` sin sesión, `verifyEmail`, `resendVerification`.

Queda fuera: mostrar en los listados de administración quién está pendiente de verificar y el carrito de invitado (tarea aparte).
