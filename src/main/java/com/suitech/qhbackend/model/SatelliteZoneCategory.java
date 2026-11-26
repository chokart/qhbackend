package com.suitech.qhbackend.model;

public enum SatelliteZoneCategory {
    AGUA_SUPERFICIAL("Agua Superficial / Laguna", "#2563eb"),
    RELAVE_HUMEDO("Relave Húmedo / Saturado", "#0d9488"),
    RELAVE_EXPUESTO("Relave Expuesto / Sedimentos", "#38bdf8"),
    RELAVE_SECO("Relave Seco / Consolidado", "#9ca3af"),
    SUELO_ROCA("Suelo / Roca / Terreno Natural", "#d97706"),
    OTRO("Otro / Sin Clasificar", "#64748b");

    private final String displayName;
    private final String defaultColor;

    SatelliteZoneCategory(String displayName, String defaultColor) {
        this.displayName = displayName;
        this.defaultColor = defaultColor;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getDefaultColor() {
        return defaultColor;
    }
}
