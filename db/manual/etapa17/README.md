# Etapa 17 - Confirmacion manual y avisos internos (scripts SQL manuales)

Estado: **aplicada en `corralon_db` el 2026-12-08**.

| Orden | Archivo | Efecto |
|---|---|---|
| 0 | `V17_00__prevalidacion.sql` | Solo lectura |
| 1 | `V17_01__payment_reviews_and_notifications.sql` | `notifications.order_id` y tabla `payment_reviews` |
| 2 | `V17_99__postvalidacion.sql` | Solo lectura |
| — | `V17_90__rollback.sql` | Reversa destructiva (protegida si hay datos) |

El backend nuevo **no arranca sin `V17_01`**. Orden: detener el backend, backup verificado, `V17_00`, `V17_01`,
`V17_99`, iniciar. No se generan avisos de compras anteriores.

- `V17_01` se ejecuta una sola vez: si ya esta aplicada falla en su primera sentencia sin cambiar nada, y `V17_00`
  responde `BLOQUEO`.
- Si `V17_01` fallara a mitad de camino, `V17_90` deshace lo que haya quedado.
- `V17_90` no borra revisiones ni avisos sin `SET @confirmar_borrado = 'SI';`. Antes de usarlo, volver al backend anterior.
