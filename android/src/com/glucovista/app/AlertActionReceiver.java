package com.glucovista.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Acción "Silenciar 30 min" de la notificación de alerta (no exportado). */
public final class AlertActionReceiver extends BroadcastReceiver {
    public static final String SILENCIAR = "com.glucovista.app.ALERTA_SILENCIAR";

    @Override
    public void onReceive(Context ctx, Intent intent) {
        if (intent == null || !SILENCIAR.equals(intent.getAction())) return;
        AlertManager.silenciar(ctx, intent.getIntExtra("min", 30));
    }
}
