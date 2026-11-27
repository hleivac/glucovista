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

    // ------------------------------------------------------------------
    // 2.3.2: miniatura automática al salir y notificación por defecto
    // ------------------------------------------------------------------
    /** Qué hacer al salir de la app (Inicio, otra app al frente o Atrás en la pantalla principal). */
    public static final String SALIR_NADA = "nada";          // comportamiento normal de Android
    public static final String SALIR_PIP = "pip";            // pedir PiP (Android 8–11)
    public static final String SALIR_PIP_AUTO = "pip-auto";  // Android 12+: el sistema entra solo (setAutoEnterEnabled)
    public static final String SALIR_VENTANA = "ventana";    // abrir la ventana flotante

    /**
     * Valor inicial de «Miniatura automática al salir» cuando todavía no está guardado:
     * activada en TV; en teléfonos/tablets desactivada, salvo en una instalación que ya estaba
     * configurada antes de la 2.3.2 (ahí se conserva lo que hacía: entrar sola a la miniatura).
     */
    public static boolean autoMiniInicial(boolean isTv, boolean instalacionExistente) {
        return isTv || instalacionExistente;
    }

    /**
     * 2.5.0, una sola vez: en teléfonos con la notificación con la glucosa activa, la miniatura
     * automática estorba (la notificación ya muestra el valor). Devuelve true si hay que apagarla.
     */
    public static boolean apagarAutoMini250(boolean isTv, Boolean autoMiniGuardado, boolean notifActiva) {
        return !isTv && Boolean.TRUE.equals(autoMiniGuardado) && notifActiva;
    }

    /** Valor efectivo del ajuste (null = no guardado: el de fábrica según el equipo). */
    public static boolean autoMini(Boolean guardado, boolean isTv) {
        return guardado != null ? guardado : isTv;
    }

    /** Acción al salir de la pantalla principal. */
    public static String alSalir(boolean isTv, int sdk, boolean pipFeature, boolean canOverlay,
                                 boolean autoMini, boolean configurada, boolean saliendo) {
        if (!autoMini || !configurada || saliendo) return SALIR_NADA;
        if (usePip(isTv, sdk, pipFeature)) return sdk >= 31 ? SALIR_PIP_AUTO : SALIR_PIP;
        return canOverlay ? SALIR_VENTANA : SALIR_NADA;
    }

    /** Parámetro setAutoEnterEnabled de PiP (Android 12+): solo con el ajuste activado. */
    public static boolean autoEnterPip(boolean isTv, int sdk, boolean pipFeature, boolean autoMini, boolean configurada, boolean saliendo) {
        return sdk >= 31 && usePip(isTv, sdk, pipFeature) && autoMini && configurada && !saliendo;
    }

    /** Atrás en la pantalla principal: "mini" (miniatura) o "sistema" (Android normal). */
    public static String atras(boolean autoMini, boolean configurada) {
        return autoMini && configurada ? "mini" : "sistema";
    }

    /**
     * Al terminar el primer uso: ¿activar la notificación con la glucosa?
     * Solo en teléfonos/tablets y si el usuario nunca la configuró (guardada == null).
     */
    public static boolean notifAlTerminarPrimerUso(boolean isTv, Boolean guardada) {
        return !isTv && guardada == null;
    }

    /**
     * Migración al abrir la 2.3.2 por primera vez: valor a guardar para la notificación, o null si
     * no hay que tocar nada. En una instalación existente que nunca la activó se guarda «false»
     * explícito (era su estado), para que el primer uso no la encienda por su cuenta.
     */
    public static Boolean notifMigrada(Boolean guardada, boolean instalacionExistente) {
        if (guardada != null || !instalacionExistente) return null;
        return Boolean.FALSE;
    }

    /** Permiso de notificaciones: "no-hace-falta" (Android ≤ 12), "concedido" o "denegado". */
    public static String permisoNotif(int sdk, boolean concedido) {
        if (sdk < 33) return "no-hace-falta";
        return concedido ? "concedido" : "denegado";
    }
}
