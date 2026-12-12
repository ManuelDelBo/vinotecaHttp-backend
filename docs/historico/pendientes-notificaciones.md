# Pendientes de notificaciones y correo

> **Documento histórico** (Sprint 2, corte previo a la verificación de correo en Angular, a las notificaciones internas y a Mercado Pago). Se conserva como registro y **no describe el estado actual**: ver [`../../README.md`](../../README.md) y [`../guia-final.md`](../guia-final.md#8-estado-y-pendientes).

Estado actualizado tras la tarea «Configurar el servicio de correo electrónico» (Sprint 2). Configuración y funcionamiento: [`configuracion-correo.md`](../configuracion-correo.md).

## Resuelto

- **Servicio de correo funcional** con Brevo (SMTP, STARTTLS) y MailHog, elegidos por variables de entorno. Causa de que antes nunca funcionara: sin `MAIL_USERNAME` el remitente quedaba vacío y cada envío fallaba en silencio.
- **ORD-04: envío posterior al commit.** Los correos salen solo si la transacción se confirma; un fallo de envío posterior se registra y no revierte la operación.
- Plantillas en español con la identidad visual del frontend; remitente configurable; timeouts; logs sin datos sensibles.
- Correos de **pedido recibido** (al crear el pedido) y de **compra confirmada** (al acreditarse el pago), sin duplicados.
- Avisos de promociones **bloqueados** (`MAIL_PROMOTIONS_ENABLED=false`), con la funcionalidad conservada.

## Pendiente

### Recuperación de contraseña por correo

**Implementada** (ver [`recuperacion-contrasena.md`](../recuperacion-contrasena.md)): correo con el enlace, límite de 3 pedidos por hora por cuenta, interruptor `app.password-recovery.enabled` (apagado por defecto) alineado con el frontend, y las cuentas pendientes reciben la verificación en lugar de la recuperación. Queda:

- **Prueba manual de punta a punta** con MailHog o Brevo y `PASSWORD_RECOVERY_ENABLED=true`.
- **Cerrar las sesiones abiertas al cambiar la contraseña** (mejora de seguridad pendiente): hoy siguen vigentes.

### Verificación de correo en el registro

**Backend resuelto** (ver [`verificacion-correo.md`](../verificacion-correo.md)): la cuenta queda pendiente hasta confirmar el correo; la verificación activa la cuenta e inicia la sesión; reenvío con límites; cambio de correo pendiente de confirmación. Falta:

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
