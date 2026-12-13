package com.utn.vinoteca.features.inventorySnapshot;

public enum SnapshotRunStatus {
    /** Captura completa del dia. Hay a lo sumo una por fecha. */
    SUCCESS,
    /** Intento fallido: no se guarda ninguna fila de inventario. */
    FAILED,
    /** Dia que termino sin captura. No se reconstruye. */
    MISSED
}
