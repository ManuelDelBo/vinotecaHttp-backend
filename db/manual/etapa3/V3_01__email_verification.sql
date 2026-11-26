-- ============================================================================
-- Etapa 3 - Verificacion de correo electronico
-- Archivo : V3_01__email_verification.sql
-- Version : 1.0 (propuesta, NO ejecutada en la base de desarrollo)
-- Motor   : MySQL 8.0
-- Tipo    : DDL aditivo + una actualizacion de datos (backfill)
--
-- Requiere:
--   - Los scripts de db/manual/etapa2 ya aplicados (V2_01..V2_05 como minimo).
--   - Backup logico completo verificado.
--   - Aplicarlo ANTES de desplegar la version de la aplicacion que lo usa:
--     la aplicacion arranca con ddl-auto=validate y no inicia sin estos objetos.
--
-- Efecto:
--   1. users.email_verified_at  : fecha de verificacion del correo.
--                                 NULL = cuenta pendiente de verificacion (sin sesion).
--   2. BACKFILL: todos los usuarios EXISTENTES quedan verificados
--      (email_verified_at = created_at, o la fecha actual si created_at fuera nulo),
--      para que sigan funcionando.
--   3. email_verification_tokens: tokens de verificacion. Solo se guarda el HASH
--      SHA-256 (hex) del token; el valor real viaja unicamente en el correo.
--
-- Decisiones aplicadas:
--   - Vencimiento (24 h), uso unico y limites de reenvio los controla la aplicacion.
--   - email: direccion que confirma el token. Si coincide con users.email es la
--     verificacion del registro; si es otra, es la confirmacion de un cambio de correo.
--   - used_at: fecha de uso O de invalidacion (al reenviar o al verificar se
--     invalidan los tokens anteriores). Se conservan para contar los envios por hora.
--   - ON DELETE CASCADE: al borrar un usuario se borran sus tokens.
--
-- Rollback: V3_90__rollback.sql (no recupera los datos de tokens).
-- ============================================================================

ALTER TABLE users
    ADD COLUMN email_verified_at DATETIME(6) NULL;

-- Usuarios existentes: siguen funcionando como verificados.
UPDATE users
   SET email_verified_at = COALESCE(created_at, NOW(6))
 WHERE email_verified_at IS NULL;

CREATE TABLE email_verification_tokens (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    user_id    BIGINT       NOT NULL,
    email      VARCHAR(255) NOT NULL,
    token_hash VARCHAR(64)  NOT NULL,
    created_at DATETIME(6)  NOT NULL,
    expires_at DATETIME(6)  NOT NULL,
    used_at    DATETIME(6)  NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_email_verification_token_hash (token_hash),
    KEY idx_email_verification_user_created (user_id, created_at),
    KEY idx_email_verification_expires (expires_at),
    CONSTRAINT fk_email_verification_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;
