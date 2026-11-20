package com.glucovista.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * Al encender el equipo o actualizar la app:
 * - reactiva la notificación con la glucosa (teléfonos) si estaba encendida;
 * - si el usuario lo pidió, abre GlucoVista al encender (Android 10+ solo lo permite
 *   cuando la app tiene el permiso «Mostrar sobre otras apps»).
 */
public final class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        String a = intent == null ? null : intent.getAction();
        boolean boot = Intent.ACTION_BOOT_COMPLETED.equals(a);
        if (!boot && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) return;
        boolean tv = Gluco.isTv(ctx);
        if (!tv && Gluco.state(ctx).getBool(GlucoseNotificationService.KEY_ENABLED, false)) {
            GlucoseNotificationService.start(ctx);
        }
        if (boot && StartPolicy.canOpenOnBoot(Gluco.settings(ctx).openOnBoot, Build.VERSION.SDK_INT, Gluco.canOverlay(ctx))) {
            Intent i = new Intent(ctx, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            try { ctx.startActivity(i); } catch (RuntimeException ignored) {}
        }
    }
}
