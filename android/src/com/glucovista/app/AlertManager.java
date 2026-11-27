package com.glucovista.app;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import java.util.Calendar;
import java.util.Map;

/**
 * Une el motor de alertas (AlertEngine, puro) con Android: se llama después de cada lectura
 * desde la lógica nativa (puente de la interfaz, ventana flotante, notificación fija y consulta
 * con pantalla apagada). Suena, publica la notificación de alerta y guarda el estado para la UI.
 */
public final class AlertManager {
    private AlertManager() {}

    static final String PREFS = "glucovista_alertas";
    static final int NOTIF_ID = 43;
    static final Object LOCK = new Object();

    static KeyValue store(Context ctx) { return new Prefs(ctx, PREFS); }

    static int minutoDelDia() {
        Calendar c = Calendar.getInstance();
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
    }

    public static AlertEngine.Decision check(Context ctx, Reading r) {
        Context app = ctx.getApplicationContext();
        synchronized (LOCK) {
            Settings s = Gluco.settings(app);
            KeyValue kv = store(app);
            AlertEngine.Estado e = AlertEngine.Estado.cargar(kv);
            long ahora = System.currentTimeMillis() / 1000L;
            AlertEngine.Decision d = AlertEngine.evaluar(s, r, ahora, minutoDelDia(), e);
            e.guardar(kv);
            guardarUltima(kv, d, r, s);
            if (d.sonar >= 0) {
                AlertSound.play(app, s.alertSound[d.sonar], s.alertVolume, s.alertSystemUri);
                notificar(app, s, d);
            } else if (d.principal < 0) {
                cancelar(app);
            }
            return d;
        }
    }

    public static void silenciar(Context ctx, int minutos) {
        Context app = ctx.getApplicationContext();
        synchronized (LOCK) {
            KeyValue kv = store(app);
            AlertEngine.Estado e = AlertEngine.Estado.cargar(kv);
            AlertEngine.silenciar(e, System.currentTimeMillis() / 1000L, Math.max(1, Math.min(240, minutos)));
            e.guardar(kv);
            kv.put("silenciadoHasta", String.valueOf(e.silenciadoHasta));
            AlertSound.stop();
            cancelar(app);
        }
    }

    /** «Entendido»: calla las alertas activas hasta que termine el episodio (urgente baja: máx. 30 min). */
    public static void entendido(Context ctx) {
        Context app = ctx.getApplicationContext();
        synchronized (LOCK) {
            KeyValue kv = store(app);
            AlertEngine.Estado e = AlertEngine.Estado.cargar(kv);
            long ahora = System.currentTimeMillis() / 1000L;
            AlertEngine.entendido(e, ahora);
            e.guardar(kv);
            Map<String, Object> m = Json.obj(Json.tryParse(kv.get("ultima", "{}")));
            if (m != null && m.get("activa") != null) {
                m.put("entendida", true);
                m.put("entendidaHasta", "ub".equals(m.get("activa")) ? ahora + AlertEngine.ENTENDIDO_UB_S : 0L);
                kv.put("ultima", Json.write(m));
            }
            AlertSound.stop();
            cancelar(app);
        }
    }

    public static void reanudar(Context ctx) {
        synchronized (LOCK) {
            KeyValue kv = store(ctx);
            AlertEngine.Estado e = AlertEngine.Estado.cargar(kv);
            AlertEngine.reanudar(e);
            e.guardar(kv);
            kv.put("silenciadoHasta", "0");
        }
    }

    static void guardarUltima(KeyValue kv, AlertEngine.Decision d, Reading r, Settings s) {
        Map<String, Object> m = Json.map();
        m.put("activa", d.principal >= 0 ? AlertEngine.TIPOS[d.principal] : null);
        m.put("nombre", d.principal >= 0 ? AlertEngine.NOMBRES[d.principal] : null);
        m.put("mensaje", d.mensaje);
        m.put("color", d.principal >= 0 ? AlertEngine.colorDe(d.principal, r, s) : null);
        m.put("silenciada", d.silenciada);
        m.put("silenciadoHasta", d.silenciadoHasta);
        m.put("entendida", d.entendida);
        m.put("entendidaHasta", d.entendidaHasta);
        m.put("repiteMin", d.principal >= 0 ? s.alertRepeat[d.principal] : 0);
        kv.put("ultima", Json.write(m));
    }

    /** Estado para la interfaz (JSON). */
    public static String estadoJson(Context ctx) {
        KeyValue kv = store(ctx);
        Map<String, Object> m = Json.obj(Json.tryParse(kv.get("ultima", "{}")));
        if (m == null) m = Json.map();
        AlertEngine.Estado e = AlertEngine.Estado.cargar(kv);
        long ahora = System.currentTimeMillis() / 1000L;
        m.put("silenciadoHasta", e.silenciadoHasta);
        m.put("silenciada", e.silenciadoHasta > ahora || Json.bool(m, "silenciada"));
        return Json.write(m);
    }

    static void notificar(Context ctx, Settings s, AlertEngine.Decision d) {
        Gluco.ensureChannels(ctx);
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        Intent abrir = new Intent(ctx, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pAbrir = PendingIntent.getActivity(ctx, 30, abrir, Gluco.pendingFlags());
        Intent sil = new Intent(ctx, AlertActionReceiver.class).setAction(AlertActionReceiver.SILENCIAR).putExtra("min", 30);
        PendingIntent pSil = PendingIntent.getBroadcast(ctx, 31, sil, Gluco.pendingFlags());
        Intent ent = new Intent(ctx, AlertActionReceiver.class).setAction(AlertActionReceiver.ENTENDIDO);
        PendingIntent pEnt = PendingIntent.getBroadcast(ctx, 32, ent, Gluco.pendingFlags());
        @SuppressWarnings("deprecation")
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(ctx, Gluco.CH_ALERTAS) : new Notification.Builder(ctx);
        int estado = d.principal == AlertEngine.SIN ? Ranges.STALE
                : d.principal == AlertEngine.UB ? Ranges.URG_LOW : d.principal == AlertEngine.B ? Ranges.LOW
                : d.principal == AlertEngine.UA ? Ranges.URG_HIGH : d.principal == AlertEngine.A ? Ranges.HIGH : Ranges.URG_LOW;
        b.setSmallIcon(ctx.getApplicationInfo().icon)
                .setContentTitle("GlucoVista: " + AlertEngine.NOMBRES[d.principal])
                .setContentText(d.mensaje)
                .setColor(Apariencia.semilla(estado, s))
                .setContentIntent(pAbrir)
                .setCategory(Notification.CATEGORY_ALARM)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setAutoCancel(false)
                .addAction(new Notification.Action.Builder(0, "Entendido", pEnt).build())
                .addAction(new Notification.Action.Builder(0, "Silenciar 30 min", pSil).build());
        if (Build.VERSION.SDK_INT < 26) {
            b.setPriority(Notification.PRIORITY_HIGH);
            b.setVibrate(new long[]{0, 400, 200, 400});
        }
        try { nm.notify(NOTIF_ID, b.build()); } catch (RuntimeException ignored) {}
    }

    static void cancelar(Context ctx) {
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.cancel(NOTIF_ID);
    }
}
