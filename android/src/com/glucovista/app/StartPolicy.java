package com.glucovista.app;

/** Regla pura (probada en el host): ¿se puede abrir la Activity al encender el equipo? */
public final class StartPolicy {
    private StartPolicy() {}

    /** Android 10+ (API 29) bloquea abrir actividades desde segundo plano salvo con «Mostrar sobre otras apps». */
    public static boolean canOpenOnBoot(boolean enabled, int sdk, boolean overlayPermission) {
        if (!enabled) return false;
        return sdk < 29 || overlayPermission;
    }
}
