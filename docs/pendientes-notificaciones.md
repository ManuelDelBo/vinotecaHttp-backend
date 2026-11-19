# Pendientes para la etapa de notificaciones

Decisión: el envío de correos (ORD-04) y la recuperación de contraseña por
email **quedan fuera de la etapa 5**. Hasta que el módulo de correo esté
implementado y probado, **la recuperación de contraseña por email no es
funcional**: el endpoint valida y limita los pedidos, pero no entrega ningún
enlace.

## Qué quedó hecho y se conserva

- `PasswordResetTokenService`: token firmado (clave derivada de `jwt.secret`,
  distinta de la de las sesiones), vence a los 30 minutos y es de un solo uso
  (lleva una huella de la contraseña vigente: al cambiarla deja de servir).
- `POST /api/auth/forgot-password`: respuesta idéntica exista o no el email,
  con límite de intentos por usuario e IP. **No envía nada.**
- `POST /api/auth/reset-password`: fija la contraseña con el token.
- `PasswordService.buildResetLink(email)`: arma el enlace
  `${app.frontend-url}/reset-password?token=...`. Hoy nadie lo llama.
- Pantallas del frontend `forgot-password` y `reset-password`.

## Qué hay que hacer al retomar

1. **ORD-04 – enviar correos solo después de confirmar la transacción.**
   Los servicios de negocio llaman hoy a `IEmailService` *dentro* de la
   transacción (`OrderService`, `OrderLifecycleService`, `PaymentService`,
   `UserService`, `PasswordService`, `OfferService`). Si la transacción se
   revierte, el correo igual puede haber salido. Solución prevista:
   `TransactionSynchronizationManager.registerSynchronization(afterCommit)`
   (o `@TransactionalEventListener(phase = AFTER_COMMIT)`), registrando el
   error sin revertir la operación si el envío falla después del commit.
2. **Método de envío del enlace.** Agregar `sendPasswordResetEmail(to, name,
   link)` a `IEmailService`/`EmailService` y llamarlo desde
   `PasswordService.requestReset` (hay un comentario `PENDIENTE` en el lugar).
   No registrar el enlace en logs: contiene el token.
3. **Configuración.** Definir `app.frontend-url` (por defecto
   `http://localhost:4200`) y las credenciales SMTP en el entorno.
4. **Probar el envío real** (SMTP de prueba) y volver a habilitar/ajustar las
   pruebas:
   - que `forgot-password` envíe un solo correo, solo a cuentas activas;
   - que el correo no salga si la transacción se revierte;
   - que un fallo de envío posterior al commit no revierta la operación.
5. **Frontend.** Decidir si el enlace «¿Olvidaste tu contraseña?» del login se
   muestra recién cuando el envío funcione.
6. Limitación documentada: cambiar la contraseña **no cierra las otras
   sesiones abiertas** (los tokens de sesión no se pueden revocar por usuario
   sin cambiar la estructura de la base).
