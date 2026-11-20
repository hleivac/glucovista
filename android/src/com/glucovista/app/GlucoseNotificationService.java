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
    private Reading last;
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
                handler.removeCallbacks(tick);       // nada de consultas con la pantalla apagada
            } else {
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
            if (!fetching) fetch();
            handler.postDelayed(this, PERIOD_MS);
        }
    };

    private void fetch() {
        fetching = true;
        final Context app = getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                Reading r = Gluco.client(app).read(Gluco.settings(app), false);
                final Notification n = build(r);
                handler.post(new Runnable() {
                    @Override public void run() {
                        fetching = false;
                        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                        if (nm != null && Gluco.state(app).getBool(KEY_ENABLED, false)) nm.notify(NOTIF_ID, n);
                    }
                });
                last = r;
            }
        }, "gv-notif").start();
    }

    Notification build(Reading r) {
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
        if (r != null && r.patient != null && r.patient.length() > 0 && fresh) text = r.patient + " · " + text;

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
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_STATUS)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .addAction(new Notification.Action.Builder(0, "Ocultar", pHide).build());
        if (Build.VERSION.SDK_INT < 26) {
            b.setPriority(Notification.PRIORITY_LOW);
            b.setSound(null);
            b.setVibrate(null);
        }
        return b.build();
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (receiverOn) {
            try { unregisterReceiver(screen); } catch (RuntimeException ignored) {}
            receiverOn = false;
        }
        super.onDestroy();
    }
}
