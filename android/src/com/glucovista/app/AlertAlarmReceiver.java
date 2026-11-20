package com.glucovista.app;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.PowerManager;

/**
 * «Alertas con la pantalla apagada» (teléfonos con la notificación fija, opción apagada por defecto):
 * cada ~5 min AlarmManager despierta a la app (setAndAllowWhileIdle, sin permiso de alarmas exactas),
 * se toma un wakelock parcial breve SOLO durante la consulta y se evalúan las alertas.
 * Android puede retrasar estas consultas cuando el equipo está en reposo profundo.
 */
public final class AlertAlarmReceiver extends BroadcastReceiver {
    static final String ACCION = "com.glucovista.app.ALERTA_CONSULTA";
    static final long INTERVALO_MS = 5 * 60 * 1000L;
    static final long WAKELOCK_MS = 40 * 1000L;

    static PendingIntent pendiente(Context ctx) {
        Intent i = new Intent(ctx, AlertAlarmReceiver.class).setAction(ACCION);
        return PendingIntent.getBroadcast(ctx, 40, i, Gluco.pendingFlags());
    }

    /** Programa la próxima consulta (solo si la opción está activa y la notificación fija también). */
    public static void programar(Context ctx) {
        Settings s = Gluco.settings(ctx);
        if (!s.alertScreenOff || !Gluco.state(ctx).getBool(GlucoseNotificationService.KEY_ENABLED, false) || Gluco.isTv(ctx)) {
            cancelar(ctx);
            return;
        }
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        long cuando = System.currentTimeMillis() + INTERVALO_MS;
        if (Build.VERSION.SDK_INT >= 23) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cuando, pendiente(ctx));
        else am.set(AlarmManager.RTC_WAKEUP, cuando, pendiente(ctx));
    }

    public static void cancelar(Context ctx) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am != null) am.cancel(pendiente(ctx));
    }

    @Override
    public void onReceive(Context ctx, Intent intent) {
        if (intent == null || !ACCION.equals(intent.getAction())) return;
        final Context app = ctx.getApplicationContext();
        PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
        if (pm != null && pm.isInteractive()) return;     // con pantalla encendida consulta la notificación fija
        final PowerManager.WakeLock wl = pm == null ? null : pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "glucovista:consulta");
        if (wl != null) wl.acquire(WAKELOCK_MS);          // breve y con tope: se suelta al terminar la consulta
        final PendingResult pr = goAsync();
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    Reading r = Gluco.client(app).read(Gluco.settings(app), false);
                    AlertManager.check(app, r);
                } catch (Throwable t) {
                    // sin lectura: la alerta «sin datos» se evaluará en la próxima consulta
                } finally {
                    try { programar(app); } catch (Throwable ignored) {}
                    if (wl != null && wl.isHeld()) wl.release();
                    pr.finish();
                }
            }
        }, "gv-alerta").start();
    }
}
