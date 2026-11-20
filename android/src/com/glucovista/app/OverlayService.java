package com.glucovista.app;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.Gravity;
import android.view.WindowManager;

/**
 * Ventana flotante propia para equipos sin Picture-in-Picture.
 * Servicio en primer plano (specialUse) que dibuja un recuadro en la esquina superior,
 * sin foco ni toques, y se actualiza cada minuto con el cliente de datos (no la Activity).
 */
@SuppressWarnings("deprecation")
public final class OverlayService extends Service {
    public static final String ACTION_STOP = "com.glucovista.app.OVERLAY_STOP";
    static final int NOTIF_ID = 41;
    static volatile boolean running;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private GlucoseView view;
    private long lastFetch;
    private volatile boolean fetching;

    public static void start(Context ctx) {
        Intent i = new Intent(ctx, OverlayService.class);
        try {
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i); else ctx.startService(i);
        } catch (RuntimeException e) {
            // Android 12+ puede rechazar iniciar servicios desde segundo plano.
        }
    }

    public static void stop(Context ctx) {
        ctx.stopService(new Intent(ctx, OverlayService.class));
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        goForeground();
        if (!Gluco.canOverlay(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (view == null) addWindow();
        running = true;
        handler.removeCallbacks(tick);
        handler.post(tick);
        return START_NOT_STICKY;
    }

    private void goForeground() {
        Gluco.ensureChannels(this);
        Intent open = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pOpen = PendingIntent.getActivity(this, 10, open, Gluco.pendingFlags());
        PendingIntent pStop = PendingIntent.getService(this, 11, new Intent(this, OverlayService.class).setAction(ACTION_STOP), Gluco.pendingFlags());
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, Gluco.CH_OVERLAY) : new Notification.Builder(this);
        b.setSmallIcon(getApplicationInfo().icon)
                .setContentTitle("GlucoVista: ventana flotante activa")
                .setContentText("Toca para volver a la app")
                .setContentIntent(pOpen)
                .setOngoing(true)
                .setShowWhen(false)
                .addAction(new Notification.Action.Builder(0, "Cerrar ventana", pStop).build());
        if (Build.VERSION.SDK_INT < 26) b.setPriority(Notification.PRIORITY_MIN);
        Notification n = b.build();
        if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(NOTIF_ID, n);
    }

    @SuppressWarnings("deprecation")
    private void addWindow() {
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        float dp = getResources().getDisplayMetrics().density;
        int type = Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                Math.round(200 * dp), Math.round(92 * dp), type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.END;
        boolean tv = Gluco.isTv(this);
        lp.x = Math.round((tv ? 40 : 12) * dp);   // margen (zona segura en TV)
        lp.y = Math.round((tv ? 28 : 36) * dp);
        if (Build.VERSION.SDK_INT >= 31) lp.alpha = 0.8f;   // no bloquear toques en teléfonos (Android 12+)
        lp.setTitle("GlucoVista");
        view = new GlucoseView(this);
        try {
            wm.addView(view, lp);
        } catch (RuntimeException e) {
            view = null;
            stopSelf();
        }
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            long now = System.currentTimeMillis();
            if (now - lastFetch >= 60000 && !fetching) fetch();
            if (view != null) view.invalidate();     // refresca "hace X min"
            handler.postDelayed(this, 20000);
        }
    };

    private void fetch() {
        fetching = true;
        lastFetch = System.currentTimeMillis();
        final Context app = getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                Settings s0 = null;
                Reading r0 = null;
                try {
                    s0 = Gluco.settings(app);
                    r0 = Gluco.client(app).read(s0, false);
                    AlertManager.check(app, r0);
                } catch (Throwable t) {
                    r0 = null;                        // nunca cerrar el proceso por una respuesta rara
                }
                final Settings s = s0;
                final Reading r = r0;
                handler.post(new Runnable() {
                    @Override public void run() {
                        fetching = false;
                        if (view != null && r != null && s != null) view.update(r, s);
                    }
                });
            }
        }, "gv-overlay").start();
    }

    @Override
    public void onDestroy() {
        running = false;
        handler.removeCallbacksAndMessages(null);
        if (view != null && wm != null) {
            try { wm.removeView(view); } catch (RuntimeException ignored) {}
        }
        view = null;
        super.onDestroy();
    }
}
