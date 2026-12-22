package com.glucovista.app;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.os.Bundle;

/**
 * Widget 2×2: nombre, hora de la lectura, número con flecha, rango y delta.
 * Se repinta después de cada lectura (app abierta, ventana flotante o notificación fija)
 * y, si no, cada 30 min con una consulta propia.
 */
public class WidgetChico extends AppWidgetProvider {
    boolean grafico() { return false; }

    @Override
    public void onUpdate(Context ctx, AppWidgetManager m, int[] ids) {
        Widgets.alActualizar(ctx, goAsync());
    }

    @Override
    public void onReceive(Context ctx, android.content.Intent i) {
        if (i != null && Widgets.ACCION_REPINTAR.equals(i.getAction())) { Widgets.alActualizar(ctx, goAsync()); return; }
        super.onReceive(ctx, i);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context ctx, AppWidgetManager m, int id, Bundle o) {
        Widgets.pintar(ctx.getApplicationContext(), m, id, grafico(), Gluco.client(ctx).ultima());   // cambió de tamaño
    }
}
