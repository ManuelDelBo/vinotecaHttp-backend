# Etapa 16 - Aviso y baja de transferencias (scripts SQL manuales)

Estado: **aplicada en `corralon_db` el 2026-12-08** (backup y registros en `backups-db`, fuera del repositorio).

| Orden | Archivo | Efecto |
|---|---|---|
| 0 | `V16_00__prevalidacion.sql` | Solo lectura |
| 1 | `V16_01__transfer_declaration.sql` | `transfer_declared_at` y `transfer_cancelled_at` en `payments` |
| 2 | `V16_99__postvalidacion.sql` | Solo lectura |
| — | `V16_90__rollback.sql` | Reversa destructiva (protegida si hay datos) |

El backend nuevo **no arranca sin `V16_01`**. Orden: detener el backend, backup verificado, `V16_00`, `V16_01`,
`V16_99`, iniciar.

Para la Etapa 2, las transferencias informadas y sin resolver son:
`payment_method = 'TRANSFER' AND status = 'PENDING' AND transfer_declared_at IS NOT NULL`. Si vence el plazo, el pago
pasa a `REJECTED` y conserva la fecha del aviso.
