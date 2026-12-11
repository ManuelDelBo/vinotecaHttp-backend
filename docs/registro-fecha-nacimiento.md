# Registro: fecha de nacimiento, mayoría de edad y contraseña

## Datos del registro (`POST /api/auth/register`)

| Campo | Regla |
|---|---|
| `name`, `lastName` | 2 a 100 caracteres |
| `email` | válido, hasta 255 caracteres |
| `password` | 8 a 72 caracteres (y 72 bytes UTF-8), **al menos una letra y un número**; sin exigir mayúsculas ni símbolos |
| `birthDate` | **obligatoria**, `AAAA-MM-DD`, de una persona de **al menos 18 años**, no futura y desde el 1-1-1900 |

La segunda contraseña («Repetir contraseña») es **solo del frontend**: no se envía al backend.

## Fecha de nacimiento (`users.birth_date`)

- Columna `DATE NOT NULL`, `LocalDate` en la entidad (`UserEntity.birthDate`): dato de calendario, sin hora ni zona horaria.
- Se valida con `@AdultBirthDate` (más `@NotNull`) en el registro público y en el alta por un administrador (`UserRequestDTO`; los empleados y administradores también deben ser mayores). Mensajes: `Birth date is required`, `Birth date cannot be in the future`, `Birth date is not valid`, `You must be at least 18 years old to create an account`.
- **Cálculo de la edad:** es mayor de edad quien nació en o antes de «hoy menos 18 años» (`LocalDate.now().minusYears(18)`), comparando la **fecha completa**, no solo los años: quien cumple 18 mañana todavía es menor. «Hoy» es la fecha del servidor. Quien nació un 29 de febrero es mayor de edad desde el 1 de marzo en los años no bisiestos.
- Un registro repetido de una cuenta pendiente actualiza su fecha (con la misma validación).
- **Dónde se devuelve:** únicamente en el **perfil propio** (`GET /api/users/me` y la respuesta de `PUT /api/users/me`), para poder mostrarla y editarla. **No** aparece en los listados de usuarios (`GET /api/users`), en el detalle por id, en el registro ni en ninguna otra respuesta: `UserResponseDTO.birthDate` es `@JsonInclude(NON_NULL)` y `UserMapper` la deja en `null`; solo `UserService.getByEmail` y `updateProfile` la completan. Al **anonimizar** una cuenta se neutraliza (queda `1900-01-01`).
- **Edición del perfil** (`PUT /api/users/me`, solo clientes): `UserProfileUpdateDTO.birthDate` es obligatoria y pasa por las mismas reglas (`@AdultBirthDate`: no futura, no anterior a 1900 y al menos 18 años). Quien tiene la fecha ficticia de la migración puede corregirla ahí. Los usuarios existentes siguen ingresando igual: el login no consulta la fecha.
- Un `PUT /api/users/me` **sin** `birthDate` responde `400` (`Birth date is required`): el frontend siempre la envía.

## Frontend

- **Fecha de nacimiento (registro y alta por un administrador):** selector de fecha nativo (`<input type="date">`) con mínimo 1900 y máximo hoy. Las fechas viajan como texto `AAAA-MM-DD` (sin zonas horarias, así que no hay corrimientos de un día). La regla (`birthDateProblem` en `user-rules.ts`) es el espejo del backend y muestra: «La fecha de nacimiento es obligatoria.», «Ingresá una fecha de nacimiento válida.», «La fecha de nacimiento no puede ser futura.» y «Debés tener al menos 18 años para crear una cuenta».
- **Repetir contraseña:** validación de grupo `passwordsMatchValidator`: no se envía el formulario mientras no coincidan, con el mensaje «Las contraseñas no coinciden.».
- **Ojo para mostrar u ocultar:** componente reutilizable `app-password-toggle` (`shared/password-toggle`). Envuelve el `<input type="password">` existente y solo cambia su `type` entre `password` y `text`: el valor, las validaciones y los formularios (reactivos y `ngModel`) no se tocan. Cada instancia es independiente; el botón es un `<button type="button">` con `aria-label` («Mostrar contraseña nueva» / «Ocultar contraseña nueva») y `aria-pressed`. Se usa en el login, el registro (las dos contraseñas), la nueva contraseña y su repetición, el cambio de contraseña del perfil (actual, nueva y repetición) y el alta de usuarios por un administrador. La edición de un administrador no tiene campo de contraseña.
- El alta por un administrador pide también la fecha de nacimiento (solo al crear).

### Mi perfil y el selector de fecha propio (`app-date-picker`)

- **Mi perfil** muestra «Fecha de nacimiento» en formato `DD/MM/AAAA` junto a los demás datos personales, y **Editar perfil** la incluye con el valor actual precargado. Se guarda con `PUT /api/users/me` y persiste (se vuelve a leer de `GET /api/users/me` al recargar). Se valida con `birthDateValidator` / `birthDateProblem` (`user-rules.ts`), la misma regla que el registro: no se duplicó lógica.
- **Selector de fecha propio** (`shared/date-picker`): reemplaza al calendario nativo, que cambia según el navegador y el dispositivo, **solo en Mi perfil** (el registro y el alta por un administrador siguen con `<input type="date">`; pasarlos al nuevo componente es cambiar una línea por pantalla).
  - Es un campo de formulario (`ControlValueAccessor`): `<app-date-picker inputId="…" formControlName="birthDate" />`. El valor es `AAAA-MM-DD` y se muestra `DD/MM/AAAA`. Acepta `min`, `max` (por defecto 1900-01-01 y hoy) y `startAt`.
  - Se llega a una fecha lejana en tres pasos: **año** (páginas de 12 años), **mes** y **día**; o mes a mes con las flechas, o con el teclado (flechas, Re Pág / Av Pág, Inicio y Fin, Esc para cerrar).
  - Las fechas fuera de rango (futuras o anteriores a 1900) aparecen deshabilitadas. Las de menores de 18 años **sí se pueden elegir** y el formulario muestra «Debés tener al menos 18 años para crear una cuenta»: la regla la aplica el validador, no el selector.
  - Usa los estilos de la tienda (`--wine-*`, bordes de 9 y 14 px, títulos en Georgia, botones y foco) y funciona en modo oscuro. En pantallas anchas es un popover junto al campo; en celulares (≤ 600 px) sube desde abajo con fondo atenuado y botones de al menos 44 px.
  - Se dibuja con el **Popover API** (capa superior del navegador) para que no lo tapen ni recorten las tarjetas de la página.
- La lógica de calendario (`calendar-math.ts`) trabaja con texto ISO y aritmética en UTC: sin corrimientos de un día por la zona horaria.

## Migración (etapa 4) — aplicada en la base de desarrollo el 2026-11-24

`db/manual/etapa4/` (`V4_01`, `V4_99`, rollback `V4_90`), ver su [README](../db/manual/etapa4/README.md). Resumen:

1. Backup lógico completo y verificado de la base de desarrollo (entonces `corralon_db`, hoy `vinoteca_bd`).
2. `V4_01__birth_date.sql` **completo y en una sola sesión**: agrega `users.birth_date`, asigna a **todos los usuarios existentes la misma fecha ficticia (hoy menos 18 años)** y la deja `NOT NULL`. No toca ninguna otra columna.
3. `V4_99__postvalidacion.sql`: sin `FALTANTE` ni `ERROR`.
4. Recién entonces, desplegar esta versión (arranca con `ddl-auto=validate` y no inicia sin la columna).

Se verificó **solo en una base descartable** (`scripts/verify-schema.ps1`). Verificado el 2026-12-11 en solo lectura: la columna `users.birth_date` **existe** en la base de desarrollo; la fecha de aplicación no está registrada aquí.
