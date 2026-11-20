package com.glucovista.app;

/**
 * Regla de miniatura (método puro, probado en el host):
 * - TV: PiP nativo solo con Android 14+ (API 34+) Y la función FEATURE_PICTURE_IN_PICTURE.
 *   Con Android 13 o menos se usa la ventana flotante propia aunque el sistema declare PiP
 *   (en esos TV el PiP del sistema suele faltar o funcionar mal); también si un TV 14+ no la tiene.
 * - Teléfonos/tablets: PiP nativo si existe la función (Android 8+, API 26); si no, ventana flotante.
 */
public final class MiniPolicy {
    private MiniPolicy() {}

    public static final String PIP = "pip";
    public static final String OVERLAY = "overlay";
    public static final String OVERLAY_NO_PERMISSION = "overlay-permiso";

    public static boolean usePip(boolean isTv, int sdk, boolean pipFeature) {
        if (!pipFeature || sdk < 26) return false;
        if (isTv) return sdk >= 34;
        return true;
    }

    /** "pip", "overlay" o "overlay-permiso" (ventana flotante, pero falta «Mostrar sobre otras apps»). */
    public static String mode(boolean isTv, int sdk, boolean pipFeature, boolean canOverlay) {
        if (usePip(isTv, sdk, pipFeature)) return PIP;
        return canOverlay ? OVERLAY : OVERLAY_NO_PERMISSION;
    }

    /** Motivo legible, para el menú. */
    public static String reason(boolean isTv, int sdk, boolean pipFeature) {
        if (usePip(isTv, sdk, pipFeature)) return "Picture-in-Picture del sistema";
        if (isTv && pipFeature && sdk < 34) return "Ventana flotante: en TV con Android 13 o anterior se usa en lugar de PiP";
        if (isTv) return "Ventana flotante: este TV no tiene Picture-in-Picture";
        return "Ventana flotante: este equipo no tiene Picture-in-Picture";
    }
}
