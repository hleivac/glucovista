package com.glucovista.app;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Configuración de GlucoVista. Mismo esquema JSON que el backend PHP.
 * Los secretos (contraseña LibreLinkUp, token Nightscout) nunca se devuelven:
 * se envía MASK y, al guardar, MASK o vacío significan "no cambiar".
 */
public final class Settings {
    public static final String MASK = "********";
    public static final List<String> SOURCES = Arrays.asList("llu", "ns", "demo");
    public static final List<String> REGIONS = Arrays.asList("auto", "us", "eu", "eu2", "de", "fr", "jp", "ap", "au", "ae", "ca", "la");
    public static final List<String> SCENARIOS = Arrays.asList("rango", "baja", "urgbaja", "alta", "urgalta", "sindatos", "ciclo");
    public static final List<String> NIGHT = Arrays.asList("off", "on", "auto");
    public static final List<String> MODES = Arrays.asList("oscuro", "claro", "auto");
    public static final List<String> STYLES = Arrays.asList("material", "ios", "aurora", "instrumento", "capas", "curva", "brisa");
    public static final List<String> PALETTES = Arrays.asList("estandar", "daltonismo", "pastel", "personalizada");
    public static final List<String> SIZES = Arrays.asList("auto", "grande", "enorme");
    public static final List<String> FLOAT_SIZES = Arrays.asList(VentanaFlotante.TAMANOS);
    public static final List<String> FLOAT_POS = Arrays.asList(VentanaFlotante.POSICIONES);
    public static final List<String> UNITS = Arrays.asList("mgdl", "mmol");
    public static final String DEFAULT_CUSTOM = "#FF4D6A,#FF9F45,#3DDC97,#FFD84D,#C48BFF";

    /**
     * 2.5.1, una sola vez: hasta la 2.5.0 se guardaba la apariencia completa aunque nadie la tocara
     * («Material» oscuro de fábrica). Si lo guardado es exactamente eso, pasa a Brisa noche (el nuevo
     * tema de partida). Cualquier otra cosa (otro estilo, modo, paleta, contraste o tamaño) se respeta.
     */
    public static boolean pasarABrisaNoche(KeyValue kv) {
        return "material".equals(kv.get("style", null))
                && igualOVacio(kv.get("appearanceMode", null), "oscuro")
                && igualOVacio(kv.get("palette", null), "estandar")
                && igualOVacio(kv.get("highContrast", null), "0")
                && igualOVacio(kv.get("numberSize", null), "auto")
                && igualOVacio(kv.get("customColors", null), DEFAULT_CUSTOM);
    }

    private static boolean igualOVacio(String v, String defecto) { return v == null || v.equals(defecto); }

    public String source = "";
    public String lluEmail = "", lluPassword = "", lluRegion = "auto";
    public String nsUrl = "", nsToken = "";
    public String patientName = "";
    public int urgLow = 55, low = 70, high = 180, urgHigh = 250;
    /** Minutos para considerar viejo el dato. Si el usuario no lo eligió, depende de la fuente (staleDefault). */
    public int staleMin = 5;
    /** El usuario eligió staleMin: se respeta tal cual y ya no sigue a la fuente. */
    public boolean staleMinSet;
    public String nightMode = "off", nightFrom = "22:00", nightTo = "07:00";
    public int nightLevel = 60;
    public String demoScenario = "rango";
    public String timezone = "";
    public boolean burnIn = true;        // protección contra pantalla quemada
    public boolean openOnBoot = false;   // abrir GlucoVista al encender el equipo
    // Apariencia
    public String appearanceMode = "oscuro", lightFrom = "07:00", lightTo = "20:00";
    /** Instalación nueva: Brisa oscuro. Un estilo ya guardado (cualquiera) se respeta. */
    public String style = "brisa", palette = "estandar", customColors = DEFAULT_CUSTOM;
    public boolean highContrast = false;
    public String numberSize = "auto", units = "mgdl";
    /** Ventana flotante: tamaño, opacidad del fondo (40–100 %) y esquina. */
    public String floatSize = "mediano", floatPos = VentanaFlotante.POSICION_DEF;
    /** El usuario eligió la posición (desde la 2.4.0); desplazamientos en milésimas, -1 = zona segura automática. */
    public boolean floatPosSet;
    public int floatDx = VentanaFlotante.DESPL_AUTO, floatDy = VentanaFlotante.DESPL_AUTO;
    public int floatOpacity = VentanaFlotante.OPACIDAD_DEF;
    // Alertas (índices: AlertEngine.UB, B, A, UA, SIN, CAIDA)
    public static final List<String> SOUNDS = Arrays.asList("insistente", "suave", "campana", "caida", "aviso", "sistema");
    /** Instalación nueva: urgente baja y sin datos (desde la 2.6). */
    public final boolean[] alertOn = {true, false, false, false, true, false};
    /** Lo que traían de fábrica las versiones anteriores: una instalación que ya guardó ajustes
     *  sin la clave de una alerta la conserva así (no se le enciende nada que no eligió). */
    static final boolean[] ALERT_ON_ANTES = {true, false, false, false, false, false};
    public final String[] alertSound = {"insistente", "suave", "suave", "insistente", "campana", "caida"};
    public final int[] alertRepeat = {5, 30, 30, 30, 30, 30};
    public int alertNoDataMin = 20, alertVolume = 80;
    public boolean alertQuiet = false, alertScreenOff = false;
    public String alertQuietFrom = "23:00", alertQuietTo = "07:00", alertSystemUri = "";
    /** No se guarda: la contraseña guardada no se pudo descifrar (clave del Keystore perdida). */
    public transient boolean secretLost = false;

    public static Settings load(KeyValue kv) {
        Settings s = new Settings();
        s.source = kv.get("source", "");
        s.lluEmail = kv.get("lluEmail", "");
        s.lluPassword = kv.get("lluPassword", "");
        s.lluRegion = kv.get("lluRegion", "auto");
        s.nsUrl = kv.get("nsUrl", "");
        s.nsToken = kv.get("nsToken", "");
        s.patientName = kv.get("patientName", "");
        s.urgLow = intOf(kv.get("urgLow", null), 55);
        s.low = intOf(kv.get("low", null), 70);
        s.high = intOf(kv.get("high", null), 180);
        s.urgHigh = intOf(kv.get("urgHigh", null), 250);
        // Hasta la 2.5.0 se guardaba staleMin sin la marca: lo que ya había se respeta tal cual (también un 5),
        // y solo una instalación nueva queda en automático.
        String sm = kv.get("staleMin", null), smSet = kv.get("staleMinSet", null);
        s.staleMin = Math.max(1, Math.min(60, intOf(sm, 5)));
        s.staleMinSet = smSet != null ? "true".equals(smSet) : sm != null;
        if (!s.staleMinSet) s.staleMin = staleDefault(s.source);
        s.nightMode = kv.get("nightMode", "off");
        s.nightFrom = kv.get("nightFrom", "22:00");
        s.nightTo = kv.get("nightTo", "07:00");
        s.nightLevel = intOf(kv.get("nightLevel", null), 60);
        s.demoScenario = kv.get("demoScenario", "rango");
        s.timezone = kv.get("timezone", "");
        s.burnIn = !"0".equals(kv.get("burnIn", "1"));
        s.openOnBoot = "1".equals(kv.get("openOnBoot", "0"));
        s.appearanceMode = oneOf(kv.get("appearanceMode", null), MODES, "oscuro");
        s.lightFrom = kv.get("lightFrom", "07:00");
        s.lightTo = kv.get("lightTo", "20:00");
        s.style = oneOf(kv.get("style", null), STYLES, "brisa");
        s.palette = oneOf(kv.get("palette", null), PALETTES, "estandar");
        String cc = Apariencia.normalizarColores(kv.get("customColors", DEFAULT_CUSTOM));
        s.customColors = cc != null ? cc : DEFAULT_CUSTOM;
        s.highContrast = "1".equals(kv.get("highContrast", "0"));
        s.numberSize = oneOf(kv.get("numberSize", null), SIZES, "auto");
        s.floatSize = oneOf(kv.get("floatSize", null), FLOAT_SIZES, "mediano");
        s.floatPosSet = "true".equals(kv.get("floatPosSet", null));
        s.floatPos = VentanaFlotante.posicionCargada(kv.get("floatPos", null), s.floatPosSet);
        s.floatDx = VentanaFlotante.desplazamiento(intOf(kv.get("floatDx", null), VentanaFlotante.DESPL_AUTO));
        s.floatDy = VentanaFlotante.desplazamiento(intOf(kv.get("floatDy", null), VentanaFlotante.DESPL_AUTO));
        s.floatOpacity = VentanaFlotante.opacidad(intOf(kv.get("floatOpacity", null), VentanaFlotante.OPACIDAD_DEF));
        s.units = oneOf(kv.get("units", null), UNITS, "mgdl");
        boolean previa = kv.get("source", null) != null;
        for (int i = 0; i < 6; i++) {
            String t = AlertEngine.TIPOS[i];
            boolean def = previa ? ALERT_ON_ANTES[i] : s.alertOn[i];
            s.alertOn[i] = "1".equals(kv.get("alert." + t + ".on", def ? "1" : "0"));
            s.alertSound[i] = oneOf(kv.get("alert." + t + ".sound", null), SOUNDS, s.alertSound[i]);
            s.alertRepeat[i] = Math.max(5, Math.min(240, intOf(kv.get("alert." + t + ".repeat", null), s.alertRepeat[i])));
        }
        s.alertNoDataMin = Math.max(10, Math.min(120, intOf(kv.get("alertNoDataMin", null), 20)));
        s.alertVolume = Math.max(0, Math.min(100, intOf(kv.get("alertVolume", null), 80)));
        s.alertQuiet = "1".equals(kv.get("alertQuiet", "0"));
        s.alertScreenOff = "1".equals(kv.get("alertScreenOff", "0"));
        s.alertQuietFrom = kv.get("alertQuietFrom", "23:00");
        s.alertQuietTo = kv.get("alertQuietTo", "07:00");
        s.alertSystemUri = kv.get("alertSystemUri", "");
        return s;
    }

    public void save(KeyValue kv) {
        kv.put("source", source);
        kv.put("lluEmail", lluEmail);
        kv.put("lluPassword", lluPassword);
        kv.put("lluRegion", lluRegion);
        kv.put("nsUrl", nsUrl);
        kv.put("nsToken", nsToken);
        kv.put("patientName", patientName);
        kv.put("urgLow", String.valueOf(urgLow));
        kv.put("low", String.valueOf(low));
        kv.put("high", String.valueOf(high));
        kv.put("urgHigh", String.valueOf(urgHigh));
        kv.put("staleMin", String.valueOf(staleMin));
        kv.put("staleMinSet", String.valueOf(staleMinSet));
        kv.put("nightMode", nightMode);
        kv.put("nightFrom", nightFrom);
        kv.put("nightTo", nightTo);
        kv.put("nightLevel", String.valueOf(nightLevel));
        kv.put("demoScenario", demoScenario);
        kv.put("timezone", timezone);
        kv.put("burnIn", burnIn ? "1" : "0");
        kv.put("openOnBoot", openOnBoot ? "1" : "0");
        kv.put("appearanceMode", appearanceMode);
        kv.put("lightFrom", lightFrom);
        kv.put("lightTo", lightTo);
        kv.put("style", style);
        kv.put("palette", palette);
        kv.put("customColors", customColors);
        kv.put("highContrast", highContrast ? "1" : "0");
        kv.put("numberSize", numberSize);
        kv.put("floatSize", floatSize);
        kv.put("floatPos", floatPos);
        kv.put("floatPosSet", String.valueOf(floatPosSet));
        kv.put("floatDx", String.valueOf(floatDx));
        kv.put("floatDy", String.valueOf(floatDy));
        kv.put("floatOpacity", String.valueOf(floatOpacity));
        kv.put("units", units);
        for (int i = 0; i < 6; i++) {
            String t = AlertEngine.TIPOS[i];
            kv.put("alert." + t + ".on", alertOn[i] ? "1" : "0");
            kv.put("alert." + t + ".sound", alertSound[i]);
            kv.put("alert." + t + ".repeat", String.valueOf(alertRepeat[i]));
        }
        kv.put("alertNoDataMin", String.valueOf(alertNoDataMin));
        kv.put("alertVolume", String.valueOf(alertVolume));
        kv.put("alertQuiet", alertQuiet ? "1" : "0");
        kv.put("alertScreenOff", alertScreenOff ? "1" : "0");
        kv.put("alertQuietFrom", alertQuietFrom);
        kv.put("alertQuietTo", alertQuietTo);
        kv.put("alertSystemUri", alertSystemUri);
    }

    public Settings copy() {
        Settings s = new Settings();
        s.source = source; s.lluEmail = lluEmail; s.lluPassword = lluPassword; s.lluRegion = lluRegion;
        s.nsUrl = nsUrl; s.nsToken = nsToken; s.patientName = patientName;
        s.urgLow = urgLow; s.low = low; s.high = high; s.urgHigh = urgHigh; s.staleMin = staleMin;
        s.staleMinSet = staleMinSet;
        s.nightMode = nightMode; s.nightFrom = nightFrom; s.nightTo = nightTo; s.nightLevel = nightLevel;
        s.demoScenario = demoScenario; s.timezone = timezone;
        s.burnIn = burnIn; s.openOnBoot = openOnBoot;
        s.appearanceMode = appearanceMode; s.lightFrom = lightFrom; s.lightTo = lightTo; s.style = style;
        s.palette = palette; s.customColors = customColors; s.highContrast = highContrast;
        s.numberSize = numberSize; s.units = units;
        s.floatSize = floatSize; s.floatPos = floatPos; s.floatOpacity = floatOpacity;
        s.floatPosSet = floatPosSet; s.floatDx = floatDx; s.floatDy = floatDy;
        System.arraycopy(alertOn, 0, s.alertOn, 0, 6);
        System.arraycopy(alertSound, 0, s.alertSound, 0, 6);
        System.arraycopy(alertRepeat, 0, s.alertRepeat, 0, 6);
        s.alertNoDataMin = alertNoDataMin; s.alertVolume = alertVolume; s.alertQuiet = alertQuiet;
        s.alertScreenOff = alertScreenOff; s.alertQuietFrom = alertQuietFrom; s.alertQuietTo = alertQuietTo;
        s.alertSystemUri = alertSystemUri; s.secretLost = secretLost;
        return s;
    }

    /** Versión para la interfaz: secretos enmascarados. */
    public Map<String, Object> toPublicMap() {
        Map<String, Object> m = Json.map();
        m.put("configured", SOURCES.contains(source));
        m.put("source", source);
        m.put("lluEmail", lluEmail);
        m.put("lluPassword", lluPassword.length() > 0 ? MASK : "");
        m.put("hasLluPassword", lluPassword.length() > 0);
        m.put("lluRegion", lluRegion);
        m.put("nsUrl", nsUrl);
        m.put("nsToken", nsToken.length() > 0 ? MASK : "");
        m.put("hasNsToken", nsToken.length() > 0);
        m.put("patientName", patientName);
        m.put("urgLow", urgLow);
        m.put("low", low);
        m.put("high", high);
        m.put("urgHigh", urgHigh);
        m.put("staleMin", staleMin);
        m.put("staleMinSet", staleMinSet);
        m.put("nightMode", nightMode);
        m.put("nightFrom", nightFrom);
        m.put("nightTo", nightTo);
        m.put("nightLevel", nightLevel);
        m.put("demoScenario", demoScenario);
        m.put("timezone", timezone);
        m.put("burnIn", burnIn);
        m.put("openOnBoot", openOnBoot);
        m.put("appearanceMode", appearanceMode);
        m.put("lightFrom", lightFrom);
        m.put("lightTo", lightTo);
        m.put("style", style);
        m.put("palette", palette);
        m.put("customColors", customColors);
        m.put("highContrast", highContrast);
        m.put("numberSize", numberSize);
        m.put("floatSize", floatSize);
        m.put("floatPos", floatPos);
        m.put("floatPosSet", floatPosSet);
        m.put("floatDx", floatDx);
        m.put("floatDy", floatDy);
        m.put("floatOpacity", floatOpacity);
        m.put("units", units);
        Map<String, Object> al = Json.map();
        for (int i = 0; i < 6; i++) {
            Map<String, Object> a = Json.map();
            a.put("on", alertOn[i]);
            a.put("sound", alertSound[i]);
            a.put("repeat", alertRepeat[i]);
            al.put(AlertEngine.TIPOS[i], a);
        }
        m.put("alerts", al);
        m.put("alertNoDataMin", alertNoDataMin);
        m.put("alertVolume", alertVolume);
        m.put("alertQuiet", alertQuiet);
        m.put("alertQuietFrom", alertQuietFrom);
        m.put("alertQuietTo", alertQuietTo);
        m.put("alertScreenOff", alertScreenOff);
        m.put("hasSystemSound", alertSystemUri.length() > 0);
        m.put("secretLost", secretLost);
        return m;
    }

    /**
     * Aplica cambios enviados por la interfaz sobre una copia de esta configuración.
     * Devuelve la nueva configuración o lanza GlucoException con el problema.
     */
    public Settings merged(Map<String, Object> in) throws GlucoException {
        Settings s = copy();
        if (in == null) throw new GlucoException("Configuración inválida");
        if (in.containsKey("source")) {
            String v = trim(Json.str(in, "source"));
            if (!SOURCES.contains(v)) throw new GlucoException("Elige una fuente de datos");
            s.source = v;
        }
        boolean claveNueva = false, tokenNuevo = false;
        if (in.containsKey("lluEmail")) s.lluEmail = limit(trim(Json.str(in, "lluEmail")), 200);
        if (in.containsKey("lluPassword")) {
            String v = Json.str(in, "lluPassword");
            if (v != null && v.length() > 0 && !MASK.equals(v)) { s.lluPassword = limit(v, 200); claveNueva = true; }
        }
        if (in.containsKey("lluRegion")) {
            String v = trim(Json.str(in, "lluRegion")).toLowerCase();
            if (v.equals("global") || v.length() == 0) v = "auto";
            if (!REGIONS.contains(v)) throw new GlucoException("Región de LibreLinkUp desconocida");
            s.lluRegion = v;
        }
        if (in.containsKey("nsUrl")) s.nsUrl = limit(trim(Json.str(in, "nsUrl")), 300);
        if (in.containsKey("nsToken")) {
            String v = Json.str(in, "nsToken");
            if (v != null && !MASK.equals(v)) {
                v = v.trim();
                if (v.length() > 0) { s.nsToken = limit(v, 200); tokenNuevo = true; }
            }
            if (Json.bool(in, "clearNsToken")) s.nsToken = "";
        }
        // Un secreto guardado nunca se envía a un destino distinto del que tenía:
        // si cambia la fuente, el correo, la región o la dirección y no viene el secreto de nuevo, se borra.
        boolean otraFuente = !s.source.equals(source);
        if (!claveNueva && (otraFuente || !s.lluEmail.equalsIgnoreCase(lluEmail) || !s.lluRegion.equals(lluRegion))) s.lluPassword = "";
        if (!tokenNuevo && (otraFuente || !mismoDestinoNs(s.nsUrl, nsUrl))) s.nsToken = "";
        if (in.containsKey("patientName")) s.patientName = limit(trim(Json.str(in, "patientName")), 30);
        s.urgLow = clampIn(in, "urgLow", s.urgLow, 30, 150);
        s.low = clampIn(in, "low", s.low, 40, 200);
        s.high = clampIn(in, "high", s.high, 100, 400);
        s.urgHigh = clampIn(in, "urgHigh", s.urgHigh, 120, 500);
        if (!(s.urgLow < s.low && s.low < s.high && s.high < s.urgHigh)) {
            throw new GlucoException("Los rangos deben cumplir: urgente baja < baja < alta < urgente alta");
        }
        // Un valor elegido se respeta siempre (aunque coincida con el automático); sin elección, sigue a la fuente.
        if (in.containsKey("staleMin") && Json.num(in, "staleMin") != null) {
            s.staleMin = clampIn(in, "staleMin", s.staleMin, 1, 60);
            s.staleMinSet = true;
        }
        if (!s.staleMinSet) s.staleMin = staleDefault(s.source);
        if (in.containsKey("nightMode")) {
            String v = trim(Json.str(in, "nightMode"));
            if (NIGHT.contains(v)) s.nightMode = v;
        }
        if (in.containsKey("nightFrom")) s.nightFrom = hhmm(Json.str(in, "nightFrom"), s.nightFrom);
        if (in.containsKey("nightTo")) s.nightTo = hhmm(Json.str(in, "nightTo"), s.nightTo);
        s.nightLevel = clampIn(in, "nightLevel", s.nightLevel, 10, 90);
        if (in.containsKey("demoScenario")) {
            String v = trim(Json.str(in, "demoScenario"));
            if (SCENARIOS.contains(v)) s.demoScenario = v;
        }
        if (in.containsKey("timezone")) s.timezone = limit(trim(Json.str(in, "timezone")), 60);
        if (in.containsKey("burnIn")) s.burnIn = Json.bool(in, "burnIn");
        if (in.containsKey("openOnBoot")) s.openOnBoot = Json.bool(in, "openOnBoot");
        if (in.containsKey("appearanceMode")) s.appearanceMode = oneOf(Json.str(in, "appearanceMode"), MODES, s.appearanceMode);
        if (in.containsKey("lightFrom")) s.lightFrom = hhmm(Json.str(in, "lightFrom"), s.lightFrom);
        if (in.containsKey("lightTo")) s.lightTo = hhmm(Json.str(in, "lightTo"), s.lightTo);
        if (in.containsKey("style")) s.style = oneOf(Json.str(in, "style"), STYLES, s.style);
        if (in.containsKey("palette")) s.palette = oneOf(Json.str(in, "palette"), PALETTES, s.palette);
        if (in.containsKey("customColors")) {
            String c = Apariencia.normalizarColores(Json.str(in, "customColors"));
            if (c == null) throw new GlucoException("Los colores personalizados deben ser 5 códigos #RRGGBB");
            s.customColors = c;   // forma canónica: la interfaz y el código nativo leen lo mismo
        }
        if (in.containsKey("highContrast")) s.highContrast = Json.bool(in, "highContrast");
        if (in.containsKey("numberSize")) s.numberSize = oneOf(Json.str(in, "numberSize"), SIZES, s.numberSize);
        if (in.containsKey("floatSize")) s.floatSize = oneOf(Json.str(in, "floatSize"), FLOAT_SIZES, s.floatSize);
        if (in.containsKey("floatPos")) s.floatPos = oneOf(Json.str(in, "floatPos"), FLOAT_POS, s.floatPos);
        if (Json.bool(in, "floatPosSet")) s.floatPosSet = true;          // elegida explícitamente en Apariencia
        s.floatDx = clampIn(in, "floatDx", s.floatDx, VentanaFlotante.DESPL_AUTO, VentanaFlotante.DESPL_MAX);
        s.floatDy = clampIn(in, "floatDy", s.floatDy, VentanaFlotante.DESPL_AUTO, VentanaFlotante.DESPL_MAX);
        s.floatOpacity = clampIn(in, "floatOpacity", s.floatOpacity, VentanaFlotante.OPACIDAD_MIN, VentanaFlotante.OPACIDAD_MAX);
        if (in.containsKey("units")) s.units = oneOf(Json.str(in, "units"), UNITS, s.units);
        Map<String, Object> al = Json.obj(in, "alerts");
        if (al != null) {
            for (int i = 0; i < 6; i++) {
                Map<String, Object> a = Json.obj(al, AlertEngine.TIPOS[i]);
                if (a == null) continue;
                if (a.containsKey("on")) s.alertOn[i] = Json.bool(a, "on");
                if (a.containsKey("sound")) s.alertSound[i] = oneOf(Json.str(a, "sound"), SOUNDS, s.alertSound[i]);
                s.alertRepeat[i] = clampIn(a, "repeat", s.alertRepeat[i], 5, 240);
            }
        }
        s.alertNoDataMin = clampIn(in, "alertNoDataMin", s.alertNoDataMin, 10, 120);
        s.alertVolume = clampIn(in, "alertVolume", s.alertVolume, 0, 100);
        if (in.containsKey("alertQuiet")) s.alertQuiet = Json.bool(in, "alertQuiet");
        if (in.containsKey("alertScreenOff")) s.alertScreenOff = Json.bool(in, "alertScreenOff");
        if (in.containsKey("alertQuietFrom")) s.alertQuietFrom = hhmm(Json.str(in, "alertQuietFrom"), s.alertQuietFrom);
        if (in.containsKey("alertQuietTo")) s.alertQuietTo = hhmm(Json.str(in, "alertQuietTo"), s.alertQuietTo);
        return s;
    }

    /**
     * Minutos automáticos para el dato viejo: Nightscout suele recibir un dato cada 5 min y tarda en
     * subirlo, así que con 5 el valor se pondría gris antes de cada lectura nueva. LibreLinkUp entrega
     * un dato por minuto.
     */
    public static int staleDefault(String source) { return "ns".equals(source) ? 10 : 5; }

    /** ¿Misma dirección de Nightscout? Compara la forma normalizada (sin barra final, minúsculas en el host). */
    static boolean mismoDestinoNs(String a, String b) {
        String na = Nightscout.normalizeUrl(a), nb = Nightscout.normalizeUrl(b);
        if (na == null || nb == null) return na == nb && trim(a).equals(trim(b));
        return Nightscout.destino(na).equals(Nightscout.destino(nb));
    }

    /** Revisa que la fuente elegida tenga lo necesario para conectarse. */
    public String missingForSource() {
        if ("llu".equals(source)) {
            if (lluEmail.length() == 0 || !lluEmail.contains("@")) return "Escribe el correo de la cuenta seguidora de LibreLinkUp";
            if (lluPassword.length() == 0) {
                if (secretLost) return "No se pudo recuperar la contraseña guardada (el almacén de claves del equipo se reinició o cambió el bloqueo de pantalla). Escríbela de nuevo en Ajustes.";
                return "Escribe la contraseña de LibreLinkUp";
            }
        } else if ("ns".equals(source)) {
            if (nsUrl.length() == 0) return "Escribe la dirección de tu Nightscout";
        } else if (!"demo".equals(source)) {
            return "Elige una fuente de datos";
        }
        return null;
    }

    /** Identifica la cuenta sin secretos (para el historial local): cambiar la clave no lo borra. */
    public String identidad() {
        return Hash.sha256Hex(source + "|" + lluEmail.toLowerCase() + "|" + lluRegion + "|" + nsUrl + "|" + ("demo".equals(source) ? demoScenario : ""));
    }

    /** Identifica la cuenta/fuente, para no mezclar cachés al cambiar de configuración. */
    public String fingerprint() {
        String base = source + "|" + lluEmail.toLowerCase() + "|" + lluRegion + "|" + Hash.sha256Hex(lluPassword)
                + "|" + nsUrl + "|" + Hash.sha256Hex(nsToken) + "|" + ("demo".equals(source) ? demoScenario : "");
        return Hash.sha256Hex(base);
    }

    // ------------------------------------------------------------------
    private static int intOf(String v, int def) {
        if (v == null) return def;
        try { return Integer.parseInt(v.trim()); } catch (NumberFormatException e) { return def; }
    }

    private static int clampIn(Map<String, Object> in, String k, int cur, int min, int max) {
        if (!in.containsKey(k)) return cur;
        Double d = Json.num(in, k);
        if (d == null) return cur;
        long v = Math.round(d);
        return (int) Math.max(min, Math.min(max, v));
    }

    private static String trim(String s) { return s == null ? "" : s.trim(); }

    private static String oneOf(String v, List<String> ok, String def) {
        if (v == null) return def;
        v = v.trim();
        return ok.contains(v) ? v : def;
    }

    private static String limit(String s, int n) { return s.length() > n ? s.substring(0, n) : s; }

    private static String hhmm(String v, String def) {
        if (v == null) return def;
        v = v.trim();
        if (!v.matches("^([01]?\\d|2[0-3]):[0-5]\\d$")) return def;
        return v.length() == 4 ? "0" + v : v;
    }
}
