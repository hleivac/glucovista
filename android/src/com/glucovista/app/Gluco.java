package com.glucovista.app;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.UiModeManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.Build;

/**
 * Estado compartido del proceso: configuración, cliente de datos único (con su caché)
 * y utilidades de plataforma. No depende de que exista la Activity.
 */
public final class Gluco {
    private Gluco() {}

    public static final String VERSION = "2.6.0";
    public static final String PREFS_CONFIG = "glucovista_config";
    public static final String PREFS_SESSION = "glucovista_session";
    public static final String PREFS_STATE = "glucovista_estado";
    public static final String CH_GLUCOSE = "glucosa";
    public static final String CH_OVERLAY = "ventana";

    public static final String CH_ALERTAS = "alertas";
    /** Claves cifradas con el AndroidKeyStore. */
    static final String[] SECRETOS_CONFIG = {"lluPassword", "nsToken"};
    static final String[] SECRETOS_SESION = {"llu.token", "llu.sal"};

    private static DataClient client;
    private static SecretBox box;
    private static SecretKeyValue config, sesion, familia, hist;

    /** Historial local cifrado (resúmenes y consumo del reservorio). */
    public static synchronized Historial historial(Context ctx) {
        if (hist == null) hist = new SecretKeyValue(state(ctx), box(ctx), Historial.SECRETOS);
        return new Historial(hist);
    }
    public static final String PREFS_FAMILIA = "glucovista_familia";

    /** Personas extra de Familia (Nightscout); sus tokens van cifrados. */
    public static synchronized Familia familia(Context ctx) {
        if (familia == null) familia = new SecretKeyValue(new Prefs(ctx, PREFS_FAMILIA), box(ctx), Familia.SECRETOS);
        return new Familia(familia);
    }

    static synchronized SecretBox box(Context ctx) {
        if (box == null) box = new KeystoreBox(ctx.getApplicationContext());
        return box;
    }

    public static synchronized DataClient client(Context ctx) {
        if (client == null) {
            // Android < 7.1 no conoce las raíces ISRG: se agregan sin relajar la validación.
            javax.net.ssl.SSLSocketFactory tls = Build.VERSION.SDK_INT < 25 ? ExtraRoots.build(ctx.getApplicationContext()) : null;
            client = new DataClient(new HttpTransport(tls), sessionStore(ctx), null);
            client.setHistorial(historial(ctx));
            final Context app = ctx.getApplicationContext();
            client.setEscucha(new DataClient.Escucha() {
                @Override public void nueva(Reading r) { Widgets.actualizar(app, r); }
            });
        }
        return client;
    }

    /** Preferencias de configuración; la contraseña y el token de Nightscout van cifrados. */
    public static synchronized SecretKeyValue configStore(Context ctx) {
        if (config == null) config = new SecretKeyValue(new Prefs(ctx, PREFS_CONFIG), box(ctx), SECRETOS_CONFIG);
        return config;
    }

    /** Sesión de LibreLinkUp; el token va cifrado. */
    public static synchronized SecretKeyValue sessionStore(Context ctx) {
        if (sesion == null) sesion = new SecretKeyValue(new Prefs(ctx, PREFS_SESSION), box(ctx), SECRETOS_SESION);
        return sesion;
    }

    /** Primer arranque tras actualizar: cifra lo que haya quedado en texto plano. */
    public static void migrarSecretos(Context ctx) {
        configStore(ctx).migrar();
        sessionStore(ctx).migrar();
    }

    /** Al cambiar de cuenta o de fuente: se borran el token y toda la sesión. */
    public static void borrarSesion(Context ctx) {
        SecretKeyValue ses = sessionStore(ctx);
        for (String k : SECRETOS_SESION) ses.remove(k);          // también la copia solo en memoria
        ctx.getApplicationContext().getSharedPreferences(PREFS_SESSION, Context.MODE_PRIVATE).edit().clear().commit();
        client(ctx).olvidar();
    }

    /** "Olvidar cuenta": borra credenciales, sesión, nombre del paciente y última lectura; conserva apariencia y alertas. */
    public static Settings olvidarCuenta(Context ctx) {
        Settings s = settings(ctx).copy();
        s.source = "";
        s.lluEmail = ""; s.lluPassword = ""; s.lluRegion = "auto";
        s.nsUrl = ""; s.nsToken = ""; s.patientName = "";
        SecretKeyValue cfg = configStore(ctx);
        for (String k : SECRETOS_CONFIG) cfg.remove(k);
        s.save(cfg);
        cfg.olvidarAviso();
        borrarSesion(ctx);
        historial(ctx).borrar();                 // el historial era de esa cuenta
        familia(ctx).borrarTodo();               // y las personas de Familia (con sus tokens)
        Widgets.actualizar(ctx, null);           // los widgets dejan de mostrar a esa persona
        AlertManager.cancelar(ctx);
        return s;
    }

    public static Prefs state(Context ctx) { return new Prefs(ctx, PREFS_STATE); }

    public static Settings settings(Context ctx) {
        SecretKeyValue kv = configStore(ctx);
        Settings s = Settings.load(kv);
        s.secretLost = kv.secretosPerdidos();
        return s;
    }

    public static boolean isTv(Context ctx) {
        PackageManager pm = ctx.getPackageManager();
        UiModeManager um = (UiModeManager) ctx.getSystemService(Context.UI_MODE_SERVICE);
        if (um != null && um.getCurrentModeType() == Configuration.UI_MODE_TYPE_TELEVISION) return true;
        return pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
                || pm.hasSystemFeature("android.software.leanback_only")
                || pm.hasSystemFeature(PackageManager.FEATURE_TELEVISION);
    }

    /** El equipo declara la función Picture-in-Picture. */
    public static boolean hasPipFeature(Context ctx) {
        return Build.VERSION.SDK_INT >= 26
                && ctx.getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE);
    }

    /** ¿Usar el PiP del sistema? (ver MiniPolicy: en TV solo con Android 14+). */
    public static boolean usePip(Context ctx) {
        return MiniPolicy.usePip(isTv(ctx), Build.VERSION.SDK_INT, hasPipFeature(ctx));
    }

    static final String KEY_AUTO_MINI = "autoMini";
    static final String KEY_MIGRADO_232 = "migrado232";
    static final String KEY_MIGRADO_250 = "migrado250";
    static final String KEY_MIGRADO_251 = "migrado251";
    /** La 2.5.0 apagó la miniatura automática (la interfaz lo avisa una vez). */
    static final String KEY_AVISO_MINI_250 = "avisoMini250";
    /** El usuario cerró la miniatura (PiP) con la cruz: la interfaz ofrece no abrirla sola. */
    static final String KEY_PIP_CERRADA = "pipCerrada";

    /** «Miniatura automática al salir» (valor efectivo). */
    public static boolean autoMini(Context ctx) {
        return MiniPolicy.autoMini(state(ctx).getBoolOrNull(KEY_AUTO_MINI), isTv(ctx));
    }

    public static void setAutoMini(Context ctx, boolean on) {
        state(ctx).putBool(KEY_AUTO_MINI, on);
        state(ctx).putBool(KEY_PIP_CERRADA, false);
    }

    /** Lee y borra la marca de «miniatura cerrada con la cruz» (solo cuenta si sigue activa la automática). */
    public static boolean tomarPipCerrada(Context ctx) {
        Prefs st = state(ctx);
        boolean v = st.getBool(KEY_PIP_CERRADA, false);
        if (v) st.putBool(KEY_PIP_CERRADA, false);
        return v && !isTv(ctx) && autoMini(ctx);
    }

    static void marcarPipCerrada(Context ctx) {
        if (!isTv(ctx) && autoMini(ctx)) state(ctx).putBool(KEY_PIP_CERRADA, true);
    }

    /** Una sola vez al abrir la 2.5.1: apariencia de fábrica antigua → Brisa noche (ver Settings.pasarABrisaNoche). */
    public static void migrar251(Context ctx) {
        Prefs st = state(ctx);
        if (st.getBool(KEY_MIGRADO_251, false)) return;
        SecretKeyValue kv = configStore(ctx);
        if (Settings.pasarABrisaNoche(kv)) kv.put("style", "brisa");
        st.putBool(KEY_MIGRADO_251, true);
    }

    /** Una sola vez al abrir la 2.5.0 (después de migrar232): ver MiniPolicy.apagarAutoMini250. */
    public static void migrar250(Context ctx) {
        Prefs st = state(ctx);
        if (st.getBool(KEY_MIGRADO_250, false)) return;
        if (MiniPolicy.apagarAutoMini250(isTv(ctx), st.getBoolOrNull(KEY_AUTO_MINI), st.getBool(GlucoseNotificationService.KEY_ENABLED, false))) {
            st.putBool(KEY_AUTO_MINI, false);
            st.putBool(KEY_AVISO_MINI_250, true);
        }
        st.putBool(KEY_MIGRADO_250, true);
    }

    /**
     * Una sola vez al abrir la 2.3.2: en instalaciones que ya estaban configuradas se guarda lo que
     * hacían hasta ahora (miniatura automática y notificación tal cual), sin cambiar su comportamiento.
     */
    public static void migrar232(Context ctx) {
        Prefs st = state(ctx);
        if (st.getBool(KEY_MIGRADO_232, false)) return;
        boolean existente = Settings.SOURCES.contains(settings(ctx).source);
        if (st.getBoolOrNull(KEY_AUTO_MINI) == null) st.putBool(KEY_AUTO_MINI, MiniPolicy.autoMiniInicial(isTv(ctx), existente));
        Boolean n = MiniPolicy.notifMigrada(st.getBoolOrNull(GlucoseNotificationService.KEY_ENABLED), existente);
        if (n != null) st.putBool(GlucoseNotificationService.KEY_ENABLED, n);
        st.putBool(KEY_MIGRADO_232, true);
    }

    public static boolean notifPermitida(Context ctx) {
        return Build.VERSION.SDK_INT < 33
                || ctx.checkSelfPermission("android.permission.POST_NOTIFICATIONS") == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    public static boolean canOverlay(Context ctx) {
        if (Build.VERSION.SDK_INT < 23) return true;   // en API 22 el permiso se concede al instalar
        return android.provider.Settings.canDrawOverlays(ctx);
    }

    /** "pip", "overlay" o "overlay-permiso" (ventana flotante, pero falta el permiso). */
    public static String miniMode(Context ctx) {
        return MiniPolicy.mode(isTv(ctx), Build.VERSION.SDK_INT, hasPipFeature(ctx), canOverlay(ctx));
    }

    /** Modo oscuro del sistema (Configuration.uiMode); null si el equipo no lo informa. */
    public static Boolean sistemaOscuro(Context ctx) {
        if (Build.VERSION.SDK_INT < 29) return null;
        int m = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        if (m == Configuration.UI_MODE_NIGHT_YES) return Boolean.TRUE;
        if (m == Configuration.UI_MODE_NIGHT_NO) return Boolean.FALSE;
        return null;
    }

    /** ¿Usar tema oscuro ahora? (ventana flotante; la interfaz web decide con la misma regla). */
    public static boolean esOscuro(Context ctx, Settings s) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        int minuto = c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE);
        return Apariencia.esOscuro(s.appearanceMode, Build.VERSION.SDK_INT, sistemaOscuro(ctx), minuto, s.lightFrom, s.lightTo);
    }

    public static void ensureChannels(Context ctx) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel g = new NotificationChannel(CH_GLUCOSE, "Notificación con la glucosa", NotificationManager.IMPORTANCE_LOW);
        g.setDescription("Notificación fija con la última glucosa");
        g.setSound(null, null);
        g.enableVibration(false);
        g.setShowBadge(false);
        g.setLockscreenVisibility(android.app.Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(g);
        NotificationChannel o = new NotificationChannel(CH_OVERLAY, "Ventana flotante", NotificationManager.IMPORTANCE_MIN);
        o.setDescription("Aviso obligatorio mientras se muestra la ventana flotante");
        o.setSound(null, null);
        o.enableVibration(false);
        o.setShowBadge(false);
        nm.createNotificationChannel(o);
        NotificationChannel al = new NotificationChannel(CH_ALERTAS, "Alertas de glucosa", NotificationManager.IMPORTANCE_HIGH);
        al.setDescription("Avisos de glucosa urgente, baja, alta o sin datos (el sonido lo pone la app)");
        al.setSound(null, null);
        al.enableVibration(true);
        al.setVibrationPattern(new long[]{0, 400, 200, 400});
        al.setLockscreenVisibility(android.app.Notification.VISIBILITY_PUBLIC);
        al.setBypassDnd(false);
        nm.createNotificationChannel(al);
    }

    public static int pendingFlags() {
        return android.app.PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= 23 ? android.app.PendingIntent.FLAG_IMMUTABLE : 0);
    }

}
