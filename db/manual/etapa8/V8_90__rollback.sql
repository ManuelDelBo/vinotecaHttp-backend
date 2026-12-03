-- ============================================================================
-- Etapa 8 - Correo simple al publicar una campana
-- Archivo : V8_90__rollback.sql
-- Tipo    : DDL de reversa. NO ejecutar salvo que haga falta volver atras.
--
-- Efecto:
--   1. Quita campaigns.send_email_on_publish (se pierde la casilla de las campanas).
--   2. Restaura last_email_sent_at y last_email_recipients (vacias: V8_01 solo las elimina si estaban vacias) y la
--      restriccion chk_campaigns_email, en la misma posicion que tenian.
-- No toca ninguna otra fila ni tabla.
-- Antes de revertir, desplegar la version de la aplicacion anterior a la V8.
-- ============================================================================

ALTER TABLE campaigns
    DROP COLUMN send_email_on_publish,
    ADD COLUMN last_email_sent_at    DATETIME(6) NULL AFTER active,
    ADD COLUMN last_email_recipients INT         NULL AFTER last_email_sent_at;

ALTER TABLE campaigns
    ADD CONSTRAINT chk_campaigns_email CHECK (
        (last_email_sent_at IS NULL AND last_email_recipients IS NULL)
        OR (last_email_sent_at IS NOT NULL AND last_email_recipients IS NOT NULL AND last_email_recipients >= 0));
