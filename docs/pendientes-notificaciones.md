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
2. Llamarlo desde `PasswordService.requestReset` (hay un comentario `PENDIENTE`) con el enlace de `PasswordService.buildResetLink`. No registrar el enlace en logs.
3. Frontend: pasar `PASSWORD_RECOVERY_ENABLED` a `true` (`src/app/config/features.ts`) para mostrar el enlace del login.
4. Pruebas: un único correo por cuenta activa y ninguno si el email no existe, con la misma respuesta pública.

### Verificación de correo en el registro

Tarea aparte. Requiere una columna `email_verified_at` en `users` (script SQL nuevo y ajuste de la línea base de `db/manual/etapa2`), un token firmado de un solo uso con vencimiento, los endpoints de verificación y reenvío, y decidir qué se bloquea hasta verificar (se recomienda el checkout y el pago).

### Ofertas

Definir a qué usuarios, cuándo y con qué condiciones se avisa una promoción. Después, habilitar `MAIL_PROMOTIONS_ENABLED`. El método `sendNewPromotionEmail` y su plantilla (`mail/promocion.*`) ya existen; `OfferService` hoy avisa a todos los clientes al activar una oferta.

### Mejoras posibles

- Reintentos o una cola persistente de envíos (hoy, un fallo se registra y el correo se pierde).
- Dominio propio con SPF, DKIM y DMARC y un remitente profesional.
- Probar las plantillas en Outlook de escritorio y Apple Mail.

## Limitaciones conocidas

- Cambiar la contraseña **no cierra las otras sesiones abiertas** (los tokens de sesión no se pueden revocar por usuario sin cambiar la estructura de la base).
- El módulo de notificaciones internas (`NotificationService`) es independiente del correo y no está conectado.
