-- ============================================================================
-- Etapa 8 - Correo simple al publicar una campana
-- Archivo : V8_01__campaign_email_on_publish.sql
-- Version : 1.0 (propuesta, NO ejecutada en la base de desarrollo)
-- Motor   : MySQL 8.0
-- Tipo    : DDL sobre UNA tabla (campaigns). No modifica ninguna fila.
--
-- Requiere:
--   - La V7 aplicada (tabla campaigns).
--   - Backup logico completo verificado.
--   - Aplicarlo ANTES de desplegar la version de la aplicacion que lo usa: arranca con ddl-auto=validate y no inicia
--     sin la columna nueva.
--
-- Cambios en campaigns:
--   1. AGREGA  send_email_on_publish BIT(1) NOT NULL DEFAULT 0  -> casilla «Enviar email al publicar la campana».
--              Las campanas existentes quedan en 0 (sin correo): ninguna cambia de comportamiento.
--   2. ELIMINA last_email_sent_at y last_email_recipients -> el registro del ultimo envio del correo manual. El correo
--              manual (con reenvio y seguimiento) se reemplazo por el correo simple al publicar, que no guarda nada.
--   3. ELIMINA la restriccion chk_campaigns_email (solo relacionaba esas dos columnas).
--
-- Proteccion contra perdida de datos: si alguna campana tiene un envio registrado en las columnas que se eliminan, el
-- script SE DETIENE con un error antes de tocar nada (primero hay que revisar esos datos; ver V8_00).
--
-- Rollback: V8_90__rollback.sql (restaura las dos columnas, vacias, y la restriccion).
-- Script de ejecucion UNICA.
-- ============================================================================

-- Guarda: se detiene (error por una tabla inexistente con un nombre explicativo) si hay datos que se perderian.
SET @envios_registrados := (SELECT COUNT(*) FROM campaigns
                             WHERE last_email_sent_at IS NOT NULL OR last_email_recipients IS NOT NULL);

SET @guarda := IF(@envios_registrados > 0,
    'DROP TABLE v8_detenido_hay_campanas_con_envio_de_correo_registrado',
    'DO 0');

PREPARE sentencia FROM @guarda;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

ALTER TABLE campaigns DROP CHECK chk_campaigns_email;

ALTER TABLE campaigns
    DROP COLUMN last_email_sent_at,
    DROP COLUMN last_email_recipients,
    ADD COLUMN send_email_on_publish BIT(1) NOT NULL DEFAULT b'0' AFTER active;
