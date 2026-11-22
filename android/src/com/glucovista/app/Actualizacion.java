package com.glucovista.app;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Actualizaciones desde GitHub Releases (lógica pura, sin Android: se prueba en el host).
 * Formato de publicación (tools/publicar-release.sh): release con etiqueta vX.Y.Z y dos assets,
 * GlucoVista-X.Y.Z.apk y glucovista-version.json. Sin credenciales: mientras el repositorio sea
 * privado la API responde 404 y la búsqueda automática no muestra nada.
 */
public final class Actualizacion {
    private Actualizacion() {}

    /** Repositorio y punto de consulta: definidos SOLO aquí. */
    public static final String REPO = "hleivac/glucovista";
    public static final String ENDPOINT = endpoint();   // calculado: no se copia como constante en otras clases

    private static String endpoint() { return "https://api.github.com/repos/" + REPO + "/releases/latest"; }
    public static final String ASSET_JSON = "glucovista-version.json";
    public static final String PAQUETE = "com.glucovista.app";

    /** Hosts permitidos para la consulta, el JSON y la APK (también en cada redirección). */
    public static final String[] HOSTS = {"api.github.com", "github.com", "objects.githubusercontent.com", "release-assets.githubusercontent.com"};
    public static final long MAX_APK = 25L * 1024 * 1024;
    public static final int MAX_JSON = 64 * 1024;
    public static final int MAX_REDIRECCIONES = 5;
    public static final int PLAZO_CONSULTA_MS = 20000;
    public static final int PLAZO_DESCARGA_MS = 5 * 60 * 1000;
    public static final long DIA_S = 86400;

    // Estados de una búsqueda
    public static final String NUEVA = "nueva", AL_DIA = "al-dia", SIN_RED = "sin-red",
            NO_PUBLICADO = "no-publicado", LIMITE = "limite", ERROR = "error", OMITIDA = "omitida";

    public static final String MSG_AL_DIA = "Tienes la última versión.";
    public static final String MSG_SIN_RED = "Sin conexión: no se pudo consultar GitHub.";
    public static final String MSG_NO_PUBLICADO = "Las actualizaciones desde la app estarán disponibles cuando el proyecto se publique.";
    public static final String MSG_LIMITE = "GitHub limitó las consultas: se volverá a intentar mañana.";

    /** ¿URL https hacia un host de la lista blanca? (sin usuario, sin puerto raro). */
    public static boolean urlPermitida(String url) {
        if (url == null || url.length() > 2000) return false;
        if (!url.regionMatches(true, 0, "https://", 0, 8)) return false;
        int i = 8, j = i;
        while (j < url.length() && "/?#".indexOf(url.charAt(j)) < 0) j++;
        String autoridad = url.substring(i, j).toLowerCase(Locale.ROOT);
        if (autoridad.indexOf('@') >= 0) return false;
        if (autoridad.endsWith(":443")) autoridad = autoridad.substring(0, autoridad.length() - 4);
        if (autoridad.indexOf(':') >= 0) return false;
        for (String h : HOSTS) if (h.equals(autoridad)) return true;
        return false;
    }

    /** Resuelve una cabecera Location (absoluta o relativa al host actual) y la valida. null si no se permite. */
    public static String redireccion(String actual, String location) {
        if (location == null || location.length() == 0) return null;
        String destino = location;
        if (location.startsWith("/") && !location.startsWith("//")) {
            int k = actual.indexOf('/', 8);
            destino = (k < 0 ? actual : actual.substring(0, k)) + location;
        }
        return urlPermitida(destino) ? destino : null;
    }

    /** -1, 0 o 1 comparando "X.Y.Z" numéricamente (2.10.0 > 2.9.3). Texto inválido = el menor. */
    public static int compararVersiones(String a, String b) {
        int[] x = partes(a), y = partes(b);
        if (x == null || y == null) return x == y ? 0 : (x == null ? -1 : 1);
        for (int i = 0; i < 3; i++) if (x[i] != y[i]) return x[i] < y[i] ? -1 : 1;
        return 0;
    }

    static int[] partes(String v) {
        if (v == null || !v.matches("^\\d{1,4}\\.\\d{1,4}\\.\\d{1,4}$")) return null;
        String[] p = v.split("\\.");
        return new int[]{Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2])};
    }

    /** Datos de glucovista-version.json ya validados. */
    public static final class Info {
        public int versionCode;
        public String versionName, apk, sha256, certSha256, notas;
        public long size;
        public int minSdk;
        public String urlApk;   // browser_download_url del asset de la APK (de la release)

        public Map<String, Object> aMapa() {
            Map<String, Object> m = Json.map();
            m.put("versionCode", versionCode);
            m.put("versionName", versionName);
            m.put("size", size);
            m.put("minSdk", minSdk);
            m.put("notas", notas);
            return m;
        }
    }

    /** Assets de la release: {urlJson, urlApk por nombre} — se elige el JSON; la APK se busca después por nombre. */
    public static final class Release {
        public String tag, urlJson;
        public List<Object> assets;
    }

    /** Lee la respuesta de /releases/latest. null si no tiene el formato esperado. */
    public static Release leerRelease(String cuerpo) {
        Map<String, Object> r = Json.obj(Json.tryParse(cuerpo));
        if (r == null || Json.bool(r, "draft") || Json.bool(r, "prerelease")) return null;
        String tag = Json.str(r, "tag_name");
        List<Object> assets = Json.arr(r, "assets");
        if (tag == null || !tag.matches("^v\\d{1,4}\\.\\d{1,4}\\.\\d{1,4}$") || assets == null || assets.size() > 50) return null;
        Release rel = new Release();
        rel.tag = tag;
        rel.assets = assets;
        rel.urlJson = urlAsset(assets, ASSET_JSON);
        return rel.urlJson == null ? null : rel;
    }

    /** browser_download_url del asset con ese nombre, solo si es de un host permitido. */
    public static String urlAsset(List<Object> assets, String nombre) {
        if (assets == null) return null;
        for (Object o : assets) {
            Map<String, Object> a = Json.obj(o);
            if (a != null && nombre.equals(Json.str(a, "name"))) {
                String u = Json.str(a, "browser_download_url");
                return urlPermitida(u) ? u : null;
            }
        }
        return null;
    }

    /**
     * Valida glucovista-version.json (estricto: tipos, rangos y formatos) y lo une con la release.
     * Devuelve null si algo no cuadra (la etiqueta debe coincidir con la versión y la APK debe existir).
     */
    public static Info leerInfo(String cuerpo, Release rel) {
        if (cuerpo == null || cuerpo.length() > MAX_JSON || rel == null) return null;
        Map<String, Object> m = Json.obj(Json.tryParse(cuerpo));
        if (m == null) return null;
        Info i = new Info();
        Double vc = Json.num(m, "versionCode"), sz = Json.num(m, "size"), ms = Json.num(m, "minSdk");
        if (vc == null || vc != Math.rint(vc) || vc < 1 || vc > 1000000000) return null;
        if (sz == null || sz != Math.rint(sz) || sz < 1 || sz > MAX_APK) return null;
        if (ms == null || ms != Math.rint(ms) || ms < 21 || ms > 100) return null;
        i.versionCode = vc.intValue();
        i.size = sz.longValue();
        i.minSdk = ms.intValue();
        i.versionName = texto(m, "versionName");
        i.apk = texto(m, "apk");
        i.sha256 = hex64(texto(m, "sha256"));
        i.certSha256 = hex64(texto(m, "certSha256"));
        String notas = texto(m, "notas");
        if (i.versionName == null || partes(i.versionName) == null) return null;
        if (!("v" + i.versionName).equals(rel.tag)) return null;
        if (i.apk == null || !i.apk.equals("GlucoVista-" + i.versionName + ".apk")) return null;
        if (i.sha256 == null || i.certSha256 == null) return null;
        if (notas == null) notas = "";
        if (notas.length() > 1500) notas = notas.substring(0, 1500);
        i.notas = notas;
        i.urlApk = urlAsset(rel.assets, i.apk);
        return i.urlApk == null ? null : i;
    }

    private static String texto(Map<String, Object> m, String k) {
        Object v = m.get(k);
        return v instanceof String ? ((String) v).trim() : null;
    }

    /** 64 cifras hexadecimales (se aceptan ":" y mayúsculas) en minúscula, o null. */
    public static String hex64(String s) {
        if (s == null) return null;
        String h = s.replace(":", "").trim().toLowerCase(Locale.ROOT);
        return h.matches("^[0-9a-f]{64}$") ? h : null;
    }

    /** Estado según el código HTTP de /releases/latest (antes de leer el cuerpo). */
    public static String estadoHttp(int codigo) {
        if (codigo == 200) return null;                     // seguir: leer la release
        if (codigo == 404) return NO_PUBLICADO;             // repositorio privado o sin releases
        if (codigo == 403) return NO_PUBLICADO;             // prohibido o límite de la API: se espera a mañana
        if (codigo == 429) return LIMITE;
        return ERROR;
    }

    /** ¿Hay que esperar hasta mañana después de esta respuesta? (límite de 60 consultas/h por IP) */
    public static boolean esperarTrasHttp(int codigo) { return codigo == 403 || codigo == 429; }

    /** Instante (epoch s) del comienzo del día siguiente, según el minuto local del día. */
    public static long manana(long ahora, int minutoDelDia) {
        return ahora + (1440L - Math.max(0, Math.min(1439, minutoDelDia))) * 60L;
    }

    /**
     * Búsqueda automática: solo con el ajuste en Automático, como máximo una vez cada 24 h
     * y nunca antes de que termine la espera por límite de la API.
     */
    public static boolean tocaBuscar(boolean automatico, long ultima, long esperaHasta, long ahora) {
        if (!automatico) return false;
        if (ahora < esperaHasta) return false;
        return ultima <= 0 || ultima > ahora || ahora - ultima >= DIA_S;
    }

    /** Búsqueda manual: siempre, salvo durante la espera por límite (no gastar consultas). */
    public static boolean manualPermitida(long esperaHasta, long ahora) { return ahora >= esperaHasta; }

    /** Estado final de una búsqueda con una release válida. */
    public static String comparar(Info info, int versionCodeInstalada, int sdk) {
        if (info == null) return ERROR;
        if (info.versionCode <= versionCodeInstalada) return AL_DIA;
        if (info.minSdk > sdk) return AL_DIA;               // la nueva no funciona en este equipo
        return NUEVA;
    }

    /** Mensaje para la interfaz según el estado. */
    public static String mensaje(String estado, Info info) {
        if (NUEVA.equals(estado) && info != null) return "Versión " + info.versionName + " disponible.";
        if (AL_DIA.equals(estado)) return MSG_AL_DIA;
        if (SIN_RED.equals(estado)) return MSG_SIN_RED;
        if (NO_PUBLICADO.equals(estado)) return MSG_NO_PUBLICADO;
        if (LIMITE.equals(estado)) return MSG_LIMITE;
        return "No se pudo consultar las actualizaciones. Se volverá a intentar más tarde.";
    }

    /**
     * Verificación de la APK descargada antes de instalar. null = todo bien; si no, el motivo.
     * certNuevo/certApp/certJson: SHA-256 en hexadecimal del certificado de firma de la APK
     * descargada, de la app en ejecución y el declarado en el JSON.
     */
    public static String verificar(String shaCalculado, Info info, long tamano, String paquete, long versionCodeNueva,
                                   long versionCodeInstalada, String certNuevo, String certApp, int minSdkApk, int sdk) {
        if (info == null) return "Faltan los datos de la versión.";
        if (tamano != info.size || tamano > MAX_APK) return "El tamaño del archivo no coincide con el publicado.";
        if (shaCalculado == null || !shaCalculado.equalsIgnoreCase(info.sha256)) return "La suma de verificación (SHA-256) no coincide: el archivo está dañado o fue alterado.";
        if (!PAQUETE.equals(paquete)) return "El archivo no es GlucoVista.";
        if (versionCodeNueva != info.versionCode) return "La versión del archivo no coincide con la publicada.";
        if (versionCodeNueva <= versionCodeInstalada) return "El archivo no es una versión más nueva que la instalada.";
        String cn = hex64(certNuevo), ca = hex64(certApp);
        if (cn == null || ca == null || !cn.equals(ca)) return "El archivo no está firmado con el mismo certificado que la app instalada.";
        if (!cn.equals(info.certSha256)) return "El certificado del archivo no coincide con el publicado.";
        int min = Math.max(minSdkApk, info.minSdk);
        if (min > sdk) return "Esta versión necesita un Android más nuevo.";
        return null;
    }
}
