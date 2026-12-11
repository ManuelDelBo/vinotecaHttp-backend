# Documentación del backend

Índice de `docs/`. Lo **vigente** describe cómo funciona el sistema hoy y se mantiene; lo **histórico** es un registro de trabajos terminados y **no debe leerse como instrucciones actuales**.

## Vigente

### Para empezar

| Documento | Para qué |
|---|---|
| [`../README.md`](../README.md) | Qué es el proyecto, tecnologías y puesta en marcha |
| [`guia-final.md`](guia-final.md) | Instalación, todas las variables de configuración, ejecución, pruebas, producción y problemas frecuentes |
| [`arquitectura.md`](arquitectura.md) | Organización del código, seguridad, flujo de compra, integraciones y decisiones de diseño |
| [`base-de-datos.md`](base-de-datos.md) | Modelo de datos, scripts SQL, entornos, respaldo y restauración |

### Por funcionalidad

| Documento | Tema |
|---|---|
| [`verificacion-correo.md`](verificacion-correo.md) | Confirmación del correo al registrarse y al cambiarlo |
| [`recuperacion-contrasena.md`](recuperacion-contrasena.md) | Recuperación de contraseña por correo |
| [`registro-fecha-nacimiento.md`](registro-fecha-nacimiento.md) | Datos del registro, mayoría de edad y contraseña |
| [`carrito-invitado.md`](carrito-invitado.md) | Carrito sin sesión y su fusión con la cuenta |
| [`precios-en-pedidos.md`](precios-en-pedidos.md) | Motor de precios y desglose congelado en el pedido |
| [`campanas-y-promociones.md`](campanas-y-promociones.md) | Campañas y promociones |
| [`estadisticas.md`](estadisticas.md) | Definición de ventas, datos y endpoints de estadísticas |
| [`configuracion-correo.md`](configuracion-correo.md) | Servicio de correo (Brevo, MailHog) y correos que se envían |
| [`configuracion-mercadopago.md`](configuracion-mercadopago.md) | Mercado Pago Checkout Pro, **solo Sandbox**: variables, webhook, conciliación y diagnóstico |
| [`imagenes-cloudinary.md`](imagenes-cloudinary.md) | Almacenamiento de imágenes |
| [`geocodificacion.md`](geocodificacion.md) | Búsqueda de direcciones con Geoapify |
| [`pruebas-integracion.md`](pruebas-integracion.md) | Instancia MySQL exclusiva y pruebas de integración |

## Histórico

Se conserva sin reescribirse para no perder la evidencia de lo que se hizo y cuándo.

| Dónde | Qué contiene |
|---|---|
| [`historico/`](historico) | Prueba de migración a Cloudinary, retiro del almacenamiento local y pendientes del Sprint 2 |
| [`../db/manual/`](../db/manual) | Scripts SQL de cada etapa y su `README` con el estado **de la fecha en que se escribió** (algunos dicen «no ejecutada» aunque hoy estén aplicados: ver [`base-de-datos.md`](base-de-datos.md#estado-en-la-base-de-desarrollo)) |
| `../migration-reports/` | Informes y hashes de la migración de imágenes del 2026-12-03 (no se versionan: están en `.gitignore`) |
