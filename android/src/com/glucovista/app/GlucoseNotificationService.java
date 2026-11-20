package com.glucovista.app;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

/**
 * Notificación fija con la glucosa (teléfonos y tablets).
 * Batería: solo consulta con la pantalla encendida (cada 60 s) y al instante al
 * encenderse/desbloquear. Con la pantalla apagada no hay consultas, alarmas ni wakelocks.
 */
@SuppressWarnings("deprecation")
public final class GlucoseNotificationService extends Service {
    public static final String ACTION_HIDE = "com.glucovista.app.NOTIF_HIDE";
    public static final String ACTION_REFRESH = "com.glucovista.app.NOTIF_REFRESH";
    public static final String KEY_ENABLED = "notif";
    static final int NOTIF_ID = 42;
    static final long PERIOD_MS = 60000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private volatile boolean fetching;
    private volatile Reading last;
    private boolean receiverOn;

    public static void start(Context ctx) {
        Intent i = new Intent(ctx, GlucoseNotificationService.class);
        try {
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i); else ctx.startService(i);
        } catch (RuntimeException ignored) {
            // inicio desde segundo plano no permitido: se reintenta al abrir la app
        }
    }

    public static void refresh(Context ctx) {
        if (!Gluco.state(ctx).getBool(KEY_ENABLED, false)) return;
        Intent i = new Intent(ctx, GlucoseNotificationService.class).setAction(ACTION_REFRESH);
        try {
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i); else ctx.startService(i);
        } catch (RuntimeException ignored) {}
    }

    public static void stop(Context ctx) {
        ctx.stopService(new Intent(ctx, GlucoseNotificationService.class));
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String a = i.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(a)) {
                handler.removeCallbacks(tick);       // sin consultas cada minuto con la pantalla apagada
                AlertAlarmReceiver.programar(c);     // salvo «Alertas con la pantalla apagada» (cada ~5 min)
            } else {
                AlertAlarmReceiver.cancelar(c);
                handler.removeCallbacks(tick);
                handler.post(tick);                  // al encender/desbloquear: al instante
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        Gluco.ensureChannels(this);
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_USER_PRESENT);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(screen, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(screen, f);
        receiverOn = true;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_HIDE.equals(action)) {
            Gluco.state(this).putBool(KEY_ENABLED, false);
            goForeground(build(null));  // obligatorio tras startForegroundService
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!Gluco.state(this).getBool(KEY_ENABLED, false) || Gluco.isTv(this)) {
            goForeground(build(null));
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        goForeground(build(last));
        programarVencimiento(last);
        handler.removeCallbacks(tick);
        handler.post(tick);
        return START_STICKY;
    }

    private void goForeground(Notification n) {
        if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(NOTIF_ID, n);
    }

    private boolean screenOn() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        return pm == null || pm.isInteractive();
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!screenOn()) return;            // se reanuda con SCREEN_ON / USER_PRESENT
            repintar();                         // aunque haya una consulta colgada, el estado se recalcula
            if (!fetching) fetch();
            handler.postDelayed(this, PERIOD_MS);
        }
    };

    /** Rehace la notificación desde la última lectura (pasa a «Sin datos recientes» a tiempo). */
    private final Runnable repintarR = new Runnable() {
        @Override public void run() { repintar(); }
    };

    private void repintar() {
        Reading r = last;
        if (r == null) return;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null && Gluco.state(this).getBool(KEY_ENABLED, false)) {
            try { nm.notify(NOTIF_ID, build(r)); } catch (RuntimeException ignored) {}
        }
        programarVencimiento(r);
    }

    /** Temporizador al segundo exacto en que la lectura deja de estar vigente. */
    private void programarVencimiento(Reading r) {
        handler.removeCallbacks(repintarR);
        if (r == null || r.time == null) return;
        long now = System.currentTimeMillis() / 1000L;
        if (!r.isFresh(now, Gluco.settings(this).staleMin)) return;
        long vence = r.time + Gluco.settings(this).staleMin * 60L + 1;
        handler.postDelayed(repintarR, Math.max(1000L, (vence - now) * 1000L));
    }

    private void fetch() {
        fetching = true;
        final Context app = getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    Reading r = Gluco.client(app).read(Gluco.settings(app), false);
                    last = r;
                    AlertManager.check(app, r);
                } catch (Throwable t) {
                    // nunca cerrar el proceso: la notificación sigue mostrando la última lectura y su antigüedad
                } finally {
                    handler.post(new Runnable() {
                        @Override public void run() {
                            fetching = false;
                            repintar();
                        }
                    });
                }
            }
        }, "gv-notif").start();
    }

    /** Notificación privada con versión pública sin el nombre del paciente (pantalla de bloqueo). */
    Notification build(Reading r) {
        Notification.Builder b = builder(r, true);
        b.setVisibility(Notification.VISIBILITY_PRIVATE);
        b.setPublicVersion(builder(r, false).setVisibility(Notification.VISIBILITY_PUBLIC).build());
        return b.build();
    }

    private Notification.Builder builder(Reading r, boolean conNombre) {
        Settings s = Gluco.settings(this);
        long now = System.currentTimeMillis() / 1000L;
        int state = Ranges.stateOf(r, s, now);
        boolean fresh = state != Ranges.STALE;
        String title, text, iconText;
        if (r == null || r.mgdl == null) {
            title = "GlucoVista";
            text = (r != null && r.error != null) ? r.error : "Leyendo glucosa…";
            iconText = "--";
        } else if (fresh) {
            String arrow = Trend.arrow(r.trend);
            title = Apariencia.textoValor(r.mgdl, s.units) + (arrow.length() > 0 ? " " + arrow : "") + "  ·  " + Ranges.SHORT[state];
            text = Ranges.ageText(r.ageMinutes(now)) + " · " + Reading.sourceName(r.source) + (r.ok ? "" : " · problema de conexión");
            iconText = Apariencia.textoValor(r.mgdl, s.units);
        } else {
            Integer age = r.ageMinutes(now);
            title = "Sin datos recientes";
            text = "Última: " + Apariencia.textoValor(r.mgdl, s.units) + " " + Apariencia.nombreUnidad(s.units) + ", " + (age == null ? "hora desconocida" : Ranges.ageText(age));
            iconText = "--";
        }
        if (conNombre && r != null && r.patient != null && r.patient.length() > 0 && fresh) text = r.patient + " · " + text;

        Intent open = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pOpen = PendingIntent.getActivity(this, 20, open, Gluco.pendingFlags());
        PendingIntent pHide = PendingIntent.getService(this, 21,
                new Intent(this, GlucoseNotificationService.class).setAction(ACTION_HIDE), Gluco.pendingFlags());

        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, Gluco.CH_GLUCOSE) : new Notification.Builder(this);
        if (Build.VERSION.SDK_INT >= 23) {
            b.setSmallIcon(Icon.createWithBitmap(Draw.numberIcon(iconText, getResources().getDisplayMetrics().density)));
        } else {
            b.setSmallIcon(getApplicationInfo().icon);
        }
        b.setContentTitle(title)
                .setContentText(text)
                .setColor(Apariencia.semilla(state, s))
                .setContentIntent(pOpen)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_STATUS)
                .addAction(new Notification.Action.Builder(0, "Ocultar", pHide).build());
        if (r != null && r.time != null && r.ageMinutes(now) != null) {
            b.setWhen(r.time * 1000L).setShowWhen(true);     // hora real de la lectura, la dibuja el sistema
        } else {
            b.setShowWhen(false);
        }
        if (Build.VERSION.SDK_INT < 26) {
            b.setPriority(Notification.PRIORITY_LOW);
            b.setSound(null);
            b.setVibrate(null);
        }
        return b;
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        AlertAlarmReceiver.cancelar(this);
        if (receiverOn) {
            try { unregisterReceiver(screen); } catch (RuntimeException ignored) {}
            receiverOn = false;
        }
        super.onDestroy();
    }
}
