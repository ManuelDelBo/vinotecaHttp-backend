package com.utn.corralon.features.inventorySnapshot;

public enum SnapshotTiming {
    /** Tomada dentro del margen posterior a las 00:00. */
    ON_TIME,
    /** Tomada despues (sistema apagado o intento fallido): refleja la hora de captured_at, no las 00:00. */
    LATE
}
