package com.glucovista.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Acciones «Entendido» y «Silenciar 30 min» de la notificación de alerta (no exportado). */
public final class AlertActionReceiver extends BroadcastReceiver {
    public static final String SILENCIAR = "com.glucovista.app.ALERTA_SILENCIAR";
    public static final String ENTENDIDO = "com.glucovista.app.ALERTA_ENTENDIDO";

    @Override
    public void onReceive(Context ctx, Intent intent) {
        if (intent == null) return;
        if (ENTENDIDO.equals(intent.getAction())) AlertManager.entendido(ctx);
        else if (SILENCIAR.equals(intent.getAction())) AlertManager.silenciar(ctx, intent.getIntExtra("min", 30));
    }
}
