package com.glucovista.app;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Bundle;
import android.widget.RemoteViews;

/** Repinta los widgets de la pantalla de inicio (teléfonos y tablets; Android TV no tiene widgets). */
final class Widgets {
    private Widgets() {}

    /** Tope de píxeles por widget (RemoteViews limita la memoria de las imágenes). */
    static final int MAX_PX = 900000;

    private static AppWidgetManager manager(Context ctx) {
        try {
            if (!ctx.getPackageManager().hasSystemFeature(PackageManager.FEATURE_APP_WIDGETS)) return null;
            return AppWidgetManager.getInstance(ctx);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Después de cada lectura: repinta todos los widgets (si hay alguno). */
    static void actualizar(Context ctx, Reading r) {
        Context app = ctx.getApplicationContext();
        AppWidgetManager m = manager(app);
        if (m == null) return;
        try {
            int[] chicos = m.getAppWidgetIds(new ComponentName(app, WidgetChico.class));
            int[] graficos = m.getAppWidgetIds(new ComponentName(app, WidgetGrafico.class));
            for (int id : chicos) pintar(app, m, id, false, r);
            for (int id : graficos) pintar(app, m, id, true, r);
            if (chicos.length + graficos.length > 0) programarViejo(app, r);
        } catch (RuntimeException ignorada) {
            // un launcher con problemas nunca debe afectar la lectura
        }
    }

    static final String ACCION_REPINTAR = "com.glucovista.app.WIDGET_REPINTAR";

    /**
     * Sin la app ni la notificación, nadie repinta el widget: se programa un repintado (con una
     * consulta) para el momento en que la lectura deja de ser vigente, así nunca queda un dato
     * viejo con aspecto de actual por más de unos minutos.
     */
    private static void programarViejo(Context app, Reading r) {
        android.app.AlarmManager am = (android.app.AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        Intent i = new Intent(app, WidgetChico.class).setAction(ACCION_REPINTAR);
        int f = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent pi = PendingIntent.getBroadcast(app, 8, i, f);
        long now = System.currentTimeMillis() / 1000L;
        if (r == null || r.time == null || !r.isFresh(now, Gluco.settings(app).staleMin)) { am.cancel(pi); return; }
        long cuando = (r.time + Gluco.settings(app).staleMin * 60L + 5) * 1000L;
        am.set(android.app.AlarmManager.RTC, cuando, pi);   // inexacta: con la pantalla apagada espera a que se encienda
    }

    /** Actualización periódica (o al agregar un widget): pinta lo que haya y consulta en segundo plano. */
    static void alActualizar(Context ctx, final BroadcastReceiver.PendingResult pr) {
        final Context app = ctx.getApplicationContext();
        actualizar(app, Gluco.client(app).ultima());
        final Settings s = Gluco.settings(app);
        if (s.missingForSource() != null) { pr.finish(); return; }
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    Reading r = Gluco.client(app).read(s, false);   // al terminar, el cliente avisa y se repinta
                    if (r.cached) actualizar(app, r);
                } catch (Throwable ignorada) {
                } finally {
                    pr.finish();
                }
            }
        }, "gv-widget").start();
    }

    static void pintar(Context ctx, AppWidgetManager m, int id, boolean grafico, Reading r) {
        String pkg = ctx.getPackageName();
        int layout = ctx.getResources().getIdentifier("widget", "layout", pkg);
        int img = ctx.getResources().getIdentifier("w_img", "id", pkg);
        int txt = ctx.getResources().getIdentifier("w_txt", "id", pkg);
        if (layout == 0 || img == 0) return;
        Settings s = Gluco.settings(ctx);
        float density = ctx.getResources().getDisplayMetrics().density;
        Bundle o = m.getAppWidgetOptions(id);
        boolean vertical = ctx.getResources().getConfiguration().orientation != Configuration.ORIENTATION_LANDSCAPE;
        int wDp = o == null ? 0 : o.getInt(vertical ? AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH : AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH);
        int hDp = o == null ? 0 : o.getInt(vertical ? AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT : AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT);
        if (wDp <= 0) wDp = grafico ? 250 : 110;
        if (hDp <= 0) hDp = 110;
        float esc = density;
        if (wDp * hDp * esc * esc > MAX_PX) esc = (float) Math.sqrt(MAX_PX / (double) (wDp * hDp));
        long now = System.currentTimeMillis() / 1000L;
        Bitmap bmp = WidgetDibujo.dibujar(r, s, Gluco.esOscuro(ctx, s), Math.round(wDp * esc), Math.round(hDp * esc), esc, grafico, now);
        RemoteViews rv = new RemoteViews(pkg, layout);
        rv.setImageViewBitmap(img, bmp);
        if (txt != 0) rv.setViewVisibility(txt, android.view.View.GONE);
        if (Build.VERSION.SDK_INT >= 15) rv.setContentDescription(img, descripcion(r, s, now));
        rv.setOnClickPendingIntent(img, abrirApp(ctx));
        m.updateAppWidget(id, rv);
    }

    static String descripcion(Reading r, Settings s, long now) {
        if (r == null || !Reading.mgdlValido(r.mgdl)) return "GlucoVista: sin datos";
        int st = Ranges.stateOf(r, s, now);
        String[] ln = VentanaFlotante.lineas(r, st, now);
        return "Glucosa " + Apariencia.textoValor(r.mgdl, s.units) + " " + Apariencia.nombreUnidad(s.units) + ", " + ln[0]
                + (st != Ranges.STALE && r.trend != null ? ", " + Trend.label(r.trend) : "") + ", " + ln[1];
    }

    private static PendingIntent abrirApp(Context ctx) {
        Intent i = new Intent(ctx, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int f = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        return PendingIntent.getActivity(ctx, 7, i, f);
    }
}
