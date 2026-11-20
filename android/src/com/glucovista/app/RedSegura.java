package com.glucovista.app;

/**
 * Reglas de red puras (sin Android) para poder probarlas en el host:
 * qué es «red local», cuándo una URL http:// sale a internet y qué raíces del sistema se copian.
 */
public final class RedSegura {
    private RedSegura() {}

    /** Host de una URL normalizada (sin puerto ni corchetes). */
    public static String host(String normalizada) {
        int i = normalizada.indexOf("://") + 3;
        int j = normalizada.indexOf('/', i);
        String h = normalizada.substring(i, j < 0 ? normalizada.length() : j).toLowerCase(java.util.Locale.ROOT);
        if (h.startsWith("[")) {
            int k = h.indexOf(']');
            return k > 0 ? h.substring(1, k) : h;
        }
        int k = h.lastIndexOf(':');
        return k >= 0 ? h.substring(0, k) : h;
    }

    /** ¿Host de la red local? IPv4 privadas/enlace local/loopback, IPv6 ULA/enlace local, ".local" o sin punto. */
    public static boolean esLocal(String host) {
        if (host == null || host.length() == 0) return false;
        String h = host.toLowerCase(java.util.Locale.ROOT);
        if (h.equals("localhost") || h.endsWith(".local")) return true;
        if (h.indexOf(':') >= 0) {                                    // IPv6
            return h.equals("::1") || h.startsWith("fc") || h.startsWith("fd") || h.startsWith("fe8")
                    || h.startsWith("fe9") || h.startsWith("fea") || h.startsWith("feb");
        }
        if (h.matches("^\\d{1,3}(\\.\\d{1,3}){3}$")) {
            String[] p = h.split("\\.");
            int a = Integer.parseInt(p[0]), b = Integer.parseInt(p[1]);
            for (String x : p) if (Integer.parseInt(x) > 255) return false;
            return a == 10 || a == 127 || (a == 192 && b == 168) || (a == 172 && b >= 16 && b <= 31) || (a == 169 && b == 254);
        }
        return h.indexOf('.') < 0;                                   // nombre de la red local sin dominio
    }

    /** true si la URL es http:// hacia un host que no es de la red local. */
    public static boolean httpPublico(String normalizada) {
        return normalizada != null && normalizada.regionMatches(true, 0, "http://", 0, 7) && !esLocal(host(normalizada));
    }

    /** AndroidCAStore nombra "system:..." las raíces del sistema y "user:..." las agregadas por el usuario. */
    public static boolean aliasDeSistema(String alias) {
        return alias != null && alias.startsWith("system:");
    }
}
