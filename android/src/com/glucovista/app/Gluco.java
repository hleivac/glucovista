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

    public static final String VERSION = "2.2.0";
    public static final String PREFS_CONFIG = "glucovista_config";
    public static final String PREFS_SESSION = "glucovista_session";
    public static final String PREFS_STATE = "glucovista_estado";
    public static final String CH_GLUCOSE = "glucosa";
    public static final String CH_OVERLAY = "ventana";

    private static DataClient client;

    public static synchronized DataClient client(Context ctx) {
        if (client == null) {
            // Android < 7.1 no conoce las raíces ISRG: se agregan sin relajar la validación.
            javax.net.ssl.SSLSocketFactory tls = Build.VERSION.SDK_INT < 25 ? ExtraRoots.build(ctx.getApplicationContext()) : null;
            client = new DataClient(new HttpTransport(tls), new Prefs(ctx, PREFS_SESSION), null);
        }
        return client;
    }

    public static Prefs configStore(Context ctx) { return new Prefs(ctx, PREFS_CONFIG); }

    public static Prefs state(Context ctx) { return new Prefs(ctx, PREFS_STATE); }

    public static Settings settings(Context ctx) { return Settings.load(configStore(ctx)); }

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
        NotificationChannel g = new NotificationChannel(CH_GLUCOSE, "Glucosa en la barra", NotificationManager.IMPORTANCE_LOW);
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
    }

    public static int pendingFlags() {
        return android.app.PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= 23 ? android.app.PendingIntent.FLAG_IMMUTABLE : 0);
    }

}
