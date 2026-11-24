# Pendientes de notificaciones y correo

Estado actualizado tras la tarea «Configurar el servicio de correo electrónico» (Sprint 2). Configuración y funcionamiento: [`configuracion-correo.md`](configuracion-correo.md).

## Resuelto

- **Servicio de correo funcional** con Brevo (SMTP, STARTTLS) y MailHog, elegidos por variables de entorno. Causa de que antes nunca funcionara: sin `MAIL_USERNAME` el remitente quedaba vacío y cada envío fallaba en silencio.
- **ORD-04: envío posterior al commit.** Los correos salen solo si la transacción se confirma; un fallo de envío posterior se registra y no revierte la operación.
- Plantillas en español con la identidad visual del frontend; remitente configurable; timeouts; logs sin datos sensibles.
- Correos de **pedido recibido** (al crear el pedido) y de **compra confirmada** (al acreditarse el pago), sin duplicados.
- Avisos de promociones **bloqueados** (`MAIL_PROMOTIONS_ENABLED=false`), con la funcionalidad conservada.

## Pendiente

### Recuperación de contraseña por correo

Existe la mayor parte (token firmado de 30 minutos y un solo uso, `POST /api/auth/forgot-password`, `POST /api/auth/reset-password`, pantallas del frontend). Falta:

1. Agregar `sendPasswordResetEmail(to, name, link)` a `IEmailService`, `AfterCommitEmailService` y `EmailService`, con su plantilla (`mail/recuperar-contrasena.html/.txt`).
2. Llamarlo desde `PasswordService.requestReset` (hay un comentario `PENDIENTE`) con el enlace de `PasswordService.buildResetLink`. No registrar el enlace en logs. Para las cuentas **pendientes de verificar** ya se envía el correo de verificación en su lugar.
3. Frontend: pasar `PASSWORD_RECOVERY_ENABLED` a `true` (`src/app/config/features.ts`) para mostrar el enlace del login.
4. Pruebas: un único correo por cuenta activa y ninguno si el email no existe, con la misma respuesta pública.

### Verificación de correo en el registro

**Backend resuelto** (ver [`verificacion-correo.md`](verificacion-correo.md)): la cuenta queda pendiente hasta confirmar el correo; la verificación activa la cuenta e inicia la sesión; reenvío con límites; cambio de correo pendiente de confirmación. Falta:

- **Frontend (Angular):** pantalla «Revisá tu correo» con reenvío, página pública `/verify-email`, manejo de `EMAIL_NOT_VERIFIED` en el login y del cambio de correo pendiente en el perfil.
- **Aplicar `db/manual/etapa3` en la base de desarrollo** (con autorización y backup), antes de desplegar esta versión.

### Ofertas

Definir a qué usuarios, cuándo y con qué condiciones se avisa una promoción. Después, habilitar `MAIL_PROMOTIONS_ENABLED`. El método `sendNewPromotionEmail` y su plantilla (`mail/promocion.*`) ya existen; `OfferService` hoy avisa a todos los clientes al activar una oferta.

### Mejoras posibles

- Reintentos o una cola persistente de envíos (hoy, un fallo se registra y el correo se pierde).
- Dominio propio con SPF, DKIM y DMARC y un remitente profesional.
- Probar las plantillas en Outlook de escritorio y Apple Mail.

## Limitaciones conocidas

- Cambiar la contraseña **no cierra las otras sesiones abiertas** (los tokens de sesión no se pueden revocar por usuario sin cambiar la estructura de la base).
- El módulo de notificaciones internas (`NotificationService`) es independiente del correo y no está conectado.
