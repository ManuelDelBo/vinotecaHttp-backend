# Etapa 18 - Cancelaciones en el historial de pagos

Estado: **aplicada en corralon_db el 2026-12-08**. Requiere V17.

Orden, con el backend detenido y un backup hecho: `V17_00`, `V17_01`, `V17_99`, `V18_00`, `V18_01`, `V18_99` y recien
entonces iniciar el backend. Sin V18 el backend arranca, pero cancelar una transferencia avisada falla.

Rollback: primero `V18_90` y, si tambien hay que deshacer V17, despues `V17_90`.
