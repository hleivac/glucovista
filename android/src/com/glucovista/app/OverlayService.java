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

    private WindowManager.LayoutParams lp;
    private String layoutClave = "";

    @SuppressWarnings("deprecation")
    private void addWindow() {
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        int type = Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE;
        // El tamaño lo decide GlucoseView según su contenido (la tarjeta no deja huecos).
        lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        // Android 12+ bloquea los toques que atraviesan ventanas de otra app más opacas que 0,8.
        // En TV no hay pantalla táctil: la ventana queda 100 % opaca (el vidrio ya es translúcido).
        if (Build.VERSION.SDK_INT >= 31 && !Gluco.isTv(this)) lp.alpha = 0.8f;
        lp.setTitle("GlucoVista");
        view = new GlucoseView(this);
        Settings s = Gluco.settings(this);
        view.update(null, s, false);
        posicionar(s);
        try {
            wm.addView(view, lp);
        } catch (RuntimeException e) {
            view = null;
            stopSelf();
        }
    }

    /** Esquina y márgenes (zona segura en TV) según los ajustes de la ventana flotante. */
    @SuppressWarnings("deprecation")
    private boolean posicionar(Settings s) {
        android.graphics.Point p = new android.graphics.Point();
        wm.getDefaultDisplay().getRealSize(p);
        String clave = s.floatPos + "|" + p.x + "x" + p.y;
        if (clave.equals(layoutClave)) return false;
        layoutClave = clave;
        int[] m = VentanaFlotante.margenes(p.x, p.y, getResources().getDisplayMetrics().density, Gluco.isTv(this), s.floatPos);
        lp.gravity = (VentanaFlotante.abajo(s.floatPos) ? Gravity.BOTTOM : Gravity.TOP)
                | (VentanaFlotante.izquierda(s.floatPos) ? Gravity.LEFT : Gravity.RIGHT);
        lp.x = m[0];
        lp.y = m[1];
        return true;
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            long now = System.currentTimeMillis();
            if (now - lastFetch >= 60000 && !fetching) fetch();
            if (view != null) { view.requestLayout(); view.invalidate(); }   // "hace X min" (puede cambiar el ancho)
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
                boolean al = false;
                try {
                    s0 = Gluco.settings(app);
                    r0 = Gluco.client(app).read(s0, false);
                    AlertEngine.Decision d = AlertManager.check(app, r0);
                    al = d != null && d.principal >= 0 && !d.silenciada;
                } catch (Throwable t) {
                    r0 = null;                        // nunca cerrar el proceso por una respuesta rara
                }
                final Settings s = s0;
                final Reading r = r0;
                final boolean alerta = al;
                handler.post(new Runnable() {
                    @Override public void run() {
                        fetching = false;
                        if (view != null && r != null && s != null) {
                            view.update(r, s, alerta);
                            try { if (posicionar(s)) wm.updateViewLayout(view, lp); } catch (RuntimeException ignored) {}
                        }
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
