package com.glucovista.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Reactiva la notificación con la glucosa tras reiniciar o actualizar la app, si estaba encendida. */
public final class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        String a = intent == null ? null : intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(a) && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) return;
        if (Gluco.isTv(ctx)) return;
        if (Gluco.state(ctx).getBool(GlucoseNotificationService.KEY_ENABLED, false)) {
            GlucoseNotificationService.start(ctx);
        }
    }
}
