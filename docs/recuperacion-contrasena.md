# Recuperación de contraseña

Una persona que olvidó su contraseña pide un enlace por correo y elige una nueva. Se habilita con `app.password-recovery.enabled` (variable `PASSWORD_RECOVERY_ENABLED`, **apagada por defecto**) y requiere el correo funcionando (`MAIL_ENABLED=true`, ver [`configuracion-correo.md`](configuracion-correo.md)).

## Configuración

| Propiedad / variable | Por defecto | Efecto |
|---|---|---|
| `app.password-recovery.enabled` / `PASSWORD_RECOVERY_ENABLED` | `false` | Interruptor general. Apagado: el pedido no envía ningún correo (ni el de recuperación ni el de verificación), responde igual que siempre y el restablecimiento se rechaza (también con enlaces ya emitidos). |
| `app.password-recovery.max-requests-per-hour-per-account` / `PASSWORD_RECOVERY_MAX_PER_HOUR` | `3` | Pedidos por hora por cuenta de destino, vengan de la IP que vengan. |

El frontend consulta `GET /api/auth/password-recovery` (`{"enabled": true|false}`, público, no depende de ninguna cuenta) **una sola vez por carga** y muestra u oculta «¿Olvidaste tu contraseña?» (login y perfil). Si la consulta falla, se considera deshabilitada. `/forgot-password` y `/reset-password` muestran «no está disponible» si está apagada.

## Flujo

1. `POST /api/auth/forgot-password {email}` → siempre `200` con el mismo mensaje.
2. Si la cuenta está **activa, habilitada y con el correo verificado**, recibe **un** correo con el botón «Restablecer mi contraseña» (el enlace vive solo en el botón; la versión de texto plano lo incluye porque no tiene botón). Se envía después de confirmar la transacción y no se registra el enlace en logs.
3. El enlace lleva a `{APP_FRONTEND_URL}/reset-password?token=…`. `POST /api/auth/reset-password {token, newPassword}` → **`200 {"token": "<sesión>"}`** (antes `204`). Luego se avisa por correo que la contraseña cambió.

## Política de la contraseña nueva

**8 a 72 caracteres, al menos una letra y al menos un número.** No se exigen mayúsculas ni símbolos. «Letra» = cualquier letra Unicode (incluye acentos y ñ); «número» = 0-9. El tope de 72 también se mide en bytes UTF-8 (límite de BCrypt).

- Se valida **en el backend** con `@PasswordPolicy` (más `@Size` y `@Utf8MaxBytes`), así que se aplica aunque alguien envíe el pedido sin Angular (`400`).
- El frontend usa exactamente la misma regla (`passwordHasLetter`, `passwordHasNumber` y `PASSWORD_REQUIREMENTS` en `user-rules.ts`) y muestra la lista de requisitos en `/reset-password`, marcando cuáles se cumplen mientras se escribe.
- Se aplica en **todos los lugares donde se elige una contraseña nueva** (registro, alta por un administrador, cambio con la sesión abierta y restablecimiento), para que no haya reglas contradictorias. **El login no la aplica**: las cuentas existentes siguen ingresando con la contraseña que tenían.
- **No se puede reutilizar la contraseña vigente:** si coincide con la actual, `409` «La nueva contraseña debe ser diferente de la actual.». El enlace **no se consume** (la contraseña no cambió), así que se puede reintentar con otra. No hay historial de contraseñas anteriores.

## Inicio de sesión después del cambio

1. `reset-password` valida el enlace y la política, cambia la contraseña y **termina la transacción**.
2. Recién entonces el controlador emite el token de sesión con el mismo mecanismo que el login y la verificación de correo (`AuthService.loadByUsername` + `JwtService.generateToken`): lleva los roles y permisos reales de la cuenta. Si el cambio no se aplica (enlace inválido, política, contraseña repetida) **nunca se devuelve token**.
3. El frontend muestra «¡Contraseña actualizada correctamente!» y **guarda la sesión recién cuando la persona presiona «Continuar»** (el token vive solo en memoria hasta entonces); después la lleva al inicio. Si había otra sesión abierta, la reemplaza y limpia el carrito local.

## Sincronización entre pestañas

Igual que con la verificación de correo (`email-verified-signal.ts`): al restablecer, la pestaña del enlace deja en `localStorage` una marca `{email, hora}` (nunca el token). La pestaña que quedó en «te enviamos el enlace» la lee con los eventos `storage`, `focus` y `visibilitychange` y muestra «¡Tu contraseña fue actualizada correctamente! Ya podés ingresar a tu cuenta» con el botón «Continuar» (va al ingreso; **no inicia sesión**, así que no hay dos sesiones). El estado de «enlace enviado» (correo, hora y mensaje) viaja en el estado del historial, por eso sobrevive a una recarga y no vuelve a mostrar el formulario ni el aviso inicial.

Limitación: solo funciona entre pestañas del mismo origen (mismo navegador y misma dirección). Desde otro navegador o dispositivo no hay aviso; esa persona usa «Continuar» o inicia sesión.

## Quién recibe qué

| Cuenta | Correo |
|---|---|
| Activa y verificada | Recuperación |
| **Pendiente de verificar** | **Verificación** (nunca el de recuperación), con el tope por hora de la cuenta. Tampoco puede restablecer la contraseña aunque tuviera un token firmado. |
| Inexistente, deshabilitada o eliminada/anonimizada | Ninguno |
| Cualquiera, con la función apagada | Ninguno |

La respuesta pública es idéntica en todos los casos: no se puede descubrir si una cuenta existe, está pendiente o deshabilitada.

## Token

- JWT firmado (HS256) con una clave derivada del secreto de la aplicación, distinta de la de las sesiones: un token de recuperación no sirve para autenticarse y uno de sesión no sirve para recuperar. No se guarda en la base.
- **Vence a los 30 minutos** y es de **un solo uso**: lleva una huella de la contraseña vigente, así que al cambiarla ese enlace y **todos los anteriores** quedan inválidos. Mensaje único para token inválido, vencido, usado o de una cuenta que ya no puede recuperar: «El enlace no es válido o ya venció. Pedí uno nuevo.»

## Límites (todos uniformes: dependen solo de lo que envía el cliente y se aplican igual a correos inexistentes)

- Por correo + IP: 5 pedidos y bloqueo temporal (`429`).
- **Por cuenta de destino: 3 pedidos por hora** (`429` con el mismo mensaje exista o no la cuenta).
- Confirmación (`reset-password`): límite por IP y de fallos.
- Los límites por cuenta y por IP viven en memoria: se reinician con la aplicación y no se comparten entre instancias.

## Con una sesión abierta

`/forgot-password` y `/reset-password` **no tienen `guestOnlyGuard`**: se puede pedir el enlace desde el perfil sin cerrar sesión y abrir el enlace del correo en el mismo navegador. Las llamadas públicas de autenticación no envían el token de sesión guardado.

## Limitación pendiente (mejora de seguridad)

**Cambiar o restablecer la contraseña no cierra las sesiones que ya estaban abiertas:** esos tokens de sesión siguen vigentes hasta vencer, porque no guardan ningún dato por usuario que permita invalidarlos. Quien tenía una sesión robada la conserva aunque la víctima cambie la contraseña. Mejora posible: incluir una huella de la contraseña (o un contador de versión de sesión) en el token y compararla en `RequestAuthenticationService`; requiere decidir el costo por petición y, si es un contador, un campo nuevo en la base.

## Despliegue

1. Correo operativo (`MAIL_ENABLED=true`, Brevo) y `APP_FRONTEND_URL` con la URL pública.
2. `PASSWORD_RECOVERY_ENABLED=true` en el entorno (en Docker: ya se pasa desde `compose.yaml`).
3. Sin migraciones.

## El enlace en logs y errores

El token de recuperación solo viaja en el correo (y en el pedido de `reset-password`). No se registra en logs ni vuelve en ningún mensaje de error; hay una prueba de integración que lo comprueba capturando los logs.
