package com.glucovista.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;

/**
 * Estado de la instalación de una actualización (PackageInstaller). No exportado: solo lo alcanza
 * el PendingIntent propio que PackageInstaller completa. Si Android pide confirmación, se abre su
 * pantalla; el resultado se avisa a la interfaz si está abierta.
 */
public final class InstallStatusReceiver extends BroadcastReceiver {
    public static final String ACCION = "com.glucovista.app.INSTALACION";

    @Override
    public void onReceive(Context ctx, Intent intent) {
        if (intent == null || !ACCION.equals(intent.getAction())) return;
        int estado = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (estado == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @SuppressWarnings("deprecation")
            Intent confirmar = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirmar != null) {
                confirmar.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try { ctx.startActivity(confirmar); } catch (RuntimeException e) { MainActivity.avisarInstalacion("error", "Android no pudo mostrar la confirmación de la instalación."); }
                MainActivity.avisarInstalacion("confirmar", null);
            }
            return;
        }
        if (estado == PackageInstaller.STATUS_SUCCESS) {
            MainActivity.avisarInstalacion("ok", null);
            return;
        }
        String msg;
        if (estado == PackageInstaller.STATUS_FAILURE_ABORTED) msg = "Instalación cancelada.";
        else if (estado == PackageInstaller.STATUS_FAILURE_CONFLICT || estado == PackageInstaller.STATUS_FAILURE_INCOMPATIBLE) msg = "Android rechazó la actualización (firma o versión incompatible).";
        else if (estado == PackageInstaller.STATUS_FAILURE_STORAGE) msg = "No hay espacio suficiente para instalar.";
        else msg = "No se pudo instalar la actualización.";
        MainActivity.avisarInstalacion("error", msg);
    }
}
