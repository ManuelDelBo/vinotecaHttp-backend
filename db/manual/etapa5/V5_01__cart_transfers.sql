-- ============================================================================
-- Etapa 5 - Transferencia del carrito de invitado (idempotencia)
-- Archivo : V5_01__cart_transfers.sql
-- Version : 1.0 (propuesta, NO ejecutada en la base de desarrollo)
-- Motor   : MySQL 8.0
-- Tipo    : DDL aditivo (una tabla nueva). No modifica ninguna tabla ni dato existente.
--
-- Requiere:
--   - Los scripts de db/manual/etapa2, etapa3 y etapa4 ya aplicados.
--   - Backup logico completo verificado.
--   - Aplicarlo ANTES de desplegar la version de la aplicacion que lo usa: la aplicacion
--     arranca con ddl-auto=validate y no inicia sin la tabla cart_transfers.
--
-- Para que sirve:
--   Cuando una persona inicia sesion (o confirma su correo) con productos en su carrito de
--   invitado, el frontend los transfiere al carrito de su cuenta con POST /api/carts/merge,
--   enviando un identificador de transferencia (transfer_id, un UUID). Esta tabla guarda una
--   fila por cada transferencia APLICADA. Si el mismo transfer_id llega de nuevo (doble clic,
--   reintento de red, otra pestaña, o despues de reiniciar el backend), el backend lo
--   reconoce, NO vuelve a sumar los productos y devuelve el carrito actual.
--
-- Como evita duplicados:
--   1. La transferencia corre en UNA transaccion con el carrito de la cuenta bloqueado
--      (SELECT ... FOR UPDATE): dos pedidos simultaneos se ponen en fila.
--   2. Dentro de esa transaccion se consulta (user_id, transfer_id): si existe, se responde sin
--      tocar el carrito. Si no existe, se aplica la transferencia e INSERTA esta fila, en la
--      MISMA transaccion: o se confirman las dos cosas o ninguna.
--   3. La clave unica uk_cart_transfers_user_transfer es la ultima defensa: si, a pesar del
--      bloqueo, dos transacciones intentaran insertar el mismo par, la segunda falla y se revierte.
--   4. Como es una tabla (no memoria), el control sobrevive a reinicios del backend.
--
-- Columnas:
--   id                 clave tecnica.
--   user_id            cuenta que recibio los productos. FK a users; ON DELETE CASCADE (al borrar
--                      un usuario, p. ej. la eliminacion definitiva, se borran sus filas).
--   transfer_id        UUID que genera el frontend para cada intento de transferencia.
--   strategy           COMBINE (suma al carrito de la cuenta) o REPLACE (lo reemplaza).
--   request_hash       SHA-256 (hex) del contenido pedido (productos, cantidades, estrategia y
--                      politica ante no disponibles). Si llega el mismo transfer_id con OTRO
--                      contenido se rechaza (409) en lugar de responder como si fuera el mismo.
--   transferred_lines  lineas del carrito de invitado que se transfirieron.
--   skipped_lines      lineas que no se transfirieron (solo con la politica SKIP autorizada por la
--                      persona). Permite repetir la misma respuesta ante un reintento.
--   created_at         cuando se aplico.
--
-- Datos personales: ninguno propio (solo ids y contadores). No se guardan productos ni precios.
-- Retencion: las filas son diminutas. created_at queda indexado para poder depurar las antiguas
--            (por ejemplo, mas de 90 dias) en el futuro; hoy no se depuran.
--
-- Rollback: V5_90__rollback.sql (descarta la tabla; solo se pierde el historial de idempotencia).
-- ============================================================================

CREATE TABLE cart_transfers (
    id                BIGINT       NOT NULL AUTO_INCREMENT,
    user_id           BIGINT       NOT NULL,
    transfer_id       VARCHAR(36)  NOT NULL,
    strategy          VARCHAR(16)  NOT NULL,
    request_hash      VARCHAR(64)  NOT NULL,
    transferred_lines INT          NOT NULL,
    skipped_lines     INT          NOT NULL,
    created_at        DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_cart_transfers_user_transfer (user_id, transfer_id),
    KEY idx_cart_transfers_created (created_at),
    CONSTRAINT fk_cart_transfers_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;
