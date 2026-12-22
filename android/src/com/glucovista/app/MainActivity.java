package com.glucovista.app;

import android.app.Activity;
import android.app.PictureInPictureParams;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Rational;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

/**
 * Activity única: WebView con la interfaz de assets/ + puente nativo.
 * Al salir de la app (Inicio, otra app, Atrás en la pantalla principal o "Modo miniatura")
 * usa Picture-in-Picture si el equipo lo tiene; si no, la ventana flotante propia.
 */
@SuppressWarnings("deprecation")
public final class MainActivity extends Activity {
    static final String START_URL = "file:///android_asset/index.html";
    static final int REQ_NOTIF = 7;
    static final int REQ_SONIDO = 8;

    WebView web;
    private JsBridge bridge;
    boolean inPip;
    boolean exiting;
    boolean iniciada;                        // entre onStart y onStop
    boolean paginaCargada;                   // la interfaz ya está lista para recibir eventos

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        Gluco.ensureChannels(this);
        Gluco.migrar232(this);               // conserva el comportamiento de instalaciones anteriores
        Gluco.migrar250(this);               // teléfonos con notificación: sin miniatura automática
        Gluco.migrar251(this);               // apariencia de fábrica antigua (Material oscuro) → Brisa noche
        actual = new java.lang.ref.WeakReference<MainActivity>(this);
        final android.content.Context app = getApplicationContext();
        new Thread(new Runnable() {          // cifra credenciales en texto plano de versiones anteriores
            @Override public void run() {
                try { Gluco.migrarSecretos(app); } catch (Throwable ignored) {}
                try { if (Actualizador.guardada(app) == null) Actualizador.limpiar(app); } catch (Throwable ignored) {}   // descargas viejas
            }
        }, "gv-migracion").start();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().getDecorView().setBackgroundColor(0xFF070A12);

        web = new WebView(this);
        web.setBackgroundColor(Color.rgb(7, 10, 18));
        web.setFocusable(true);
        web.setFocusableInTouchMode(true);
        WebSettings ws = web.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setAllowContentAccess(false);
        ws.setAllowFileAccess(false);          // file:///android_asset sigue funcionando
        ws.setAllowFileAccessFromFileURLs(false);
        ws.setAllowUniversalAccessFromFileURLs(false);
        ws.setSupportZoom(false);
        ws.setBuiltInZoomControls(false);
        ws.setTextZoom(100);
        ws.setMediaPlaybackRequiresUserGesture(true);
        ws.setCacheMode(WebSettings.LOAD_NO_CACHE);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, String url) { return !url.startsWith(START_URL); }
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                return !req.getUrl().toString().startsWith(START_URL);
            }
            @Override public void onPageFinished(WebView v, String url) { paginaCargada = true; pushCompact(); }
        });
        web.setWebChromeClient(new WebChromeClient());
        bridge = new JsBridge(this);
        web.addJavascriptInterface(bridge, "GlucoVistaAndroid");
        setContentView(web);
        web.loadUrl(START_URL);
        web.requestFocus();
        updatePipParams();
        if (!Gluco.isTv(this) && Gluco.state(this).getBool(GlucoseNotificationService.KEY_ENABLED, false)) {
            GlucoseNotificationService.start(this);
        }
    }

    // ------------------------------------------------------------------
    // Ciclo de vida
    // ------------------------------------------------------------------
    @Override
    protected void onStart() {
        super.onStart();
        iniciada = true;
        // Con la interfaz ya cargada se avisa aquí; en un arranque en frío lo lee getPlatform()
        if (paginaCargada && Gluco.tomarPipCerrada(this)) js("window.GV&&GV.nativeEvent('pip-cerrada')");
        OverlayService.stop(this);           // al volver a la app la ventana flotante desaparece (y cualquier prueba)
        if (web != null) {
            web.onResume();
            web.resumeTimers();
        }
        js("window.GV&&GV.setPolling(true)");
    }

    @Override
    protected void onResume() {
        super.onResume();
        immersive();
        updatePipParams();
    }

    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        String a = alSalir();
        if (MiniPolicy.SALIR_PIP.equals(a)) enterPip();               // Android 8–11
        else if (MiniPolicy.SALIR_VENTANA.equals(a)) showOverlay();
        // SALIR_PIP_AUTO: en Android 12+ entra solo (setAutoEnterEnabled); SALIR_NADA: Android normal
    }

    @Override
    protected void onStop() {
        super.onStop();
        iniciada = false;
        if (isChangingConfigurations()) return;
        // Detenida mientras estaba en PiP: el usuario cerró la miniatura con la cruz
        if (inPip || (Build.VERSION.SDK_INT >= 24 && isInPictureInPictureMode())) Gluco.marcarPipCerrada(this);
        if (!inPip && MiniPolicy.SALIR_VENTANA.equals(alSalir()) && !OverlayService.running) {
            showOverlay();   // respaldo: p. ej. otra app pasó al frente sin onUserLeaveHint
        }
        if (!inPip && web != null) {
            js("window.GV&&GV.setPolling(false)");
            web.onPause();
            web.pauseTimers();
        }
    }

    // ------------------------------------------------------------------
    // Actualizaciones: resultado de la instalación (InstallStatusReceiver)
    // ------------------------------------------------------------------
    private static volatile java.lang.ref.WeakReference<MainActivity> actual;

    static void avisarInstalacion(String estado, String mensaje) {
        java.lang.ref.WeakReference<MainActivity> w = actual;
        MainActivity a = w == null ? null : w.get();
        if (a != null) a.js("window.GV&&GV.nativeEvent('upd-instalacion'," + Json.write(estado) + "," + (mensaje == null ? "null" : Json.write(mensaje)) + ")");
    }

    static void avisarPruebaFin() {
        java.lang.ref.WeakReference<MainActivity> w = actual;
        MainActivity a = w == null ? null : w.get();
        if (a != null) a.js("window.GV&&GV.nativeEvent('prueba-fin')");
    }

    /** «Instalar apps desconocidas» para GlucoVista (Android 8+). false si el equipo no tiene ese ajuste. */
    boolean openInstallSettings() {
        if (Build.VERSION.SDK_INT < 26) return false;
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
            return true;
        } catch (RuntimeException e) {
            return false;    // muchos TV no tienen esta pantalla: la interfaz explica la instalación por ADB
        }
    }

    @Override
    protected void onDestroy() {
        if (actual != null && actual.get() == this) actual = null;
        if (web != null) {
            web.removeJavascriptInterface("GlucoVistaAndroid");
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) immersive();
    }

    private void immersive() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    /** Acción al salir según «Miniatura automática al salir» (MiniPolicy, puro y probado). */
    private String alSalir() {
        return MiniPolicy.alSalir(Gluco.isTv(this), Build.VERSION.SDK_INT, Gluco.hasPipFeature(this), Gluco.canOverlay(this),
                Gluco.autoMini(this), configured(), exiting);
    }

    boolean configured() {
        return Settings.SOURCES.contains(Gluco.settings(this).source);
    }

    // ------------------------------------------------------------------
    // Picture-in-Picture / ventana flotante
    // ------------------------------------------------------------------
    void updatePipParams() {
        if (!Gluco.usePip(this)) return;
        try {
            setPictureInPictureParams(pipParams());
        } catch (RuntimeException ignored) {}
    }

    private PictureInPictureParams pipParams() {
        PictureInPictureParams.Builder b = new PictureInPictureParams.Builder().setAspectRatio(new Rational(16, 9));
        if (Build.VERSION.SDK_INT >= 31) {
            b.setAutoEnterEnabled(MiniPolicy.autoEnterPip(Gluco.isTv(this), Build.VERSION.SDK_INT, Gluco.hasPipFeature(this),
                    Gluco.autoMini(this), configured(), exiting));
            b.setSeamlessResizeEnabled(false);
        }
        if (Build.VERSION.SDK_INT >= 33) b.setTitle("GlucoVista");
        return b.build();
    }

    void enterPip() {
        if (!Gluco.usePip(this) || isInPictureInPictureMode()) return;
        try {
            enterPictureInPictureMode(pipParams());
        } catch (RuntimeException e) {
            // Algunos equipos declaran PiP pero lo rechazan: usar la ventana flotante.
            if (Gluco.canOverlay(this)) {
                showOverlay();
                moveTaskToBack(true);
            }
        }
    }

    private void showOverlay() {
        OverlayService.start(this);
    }

    /** Modo miniatura pedido por el menú o por Atrás en la pantalla principal. */
    void enterMiniMode() {
        if (Gluco.usePip(this)) {
            enterPip();
        } else if (Gluco.canOverlay(this)) {
            showOverlay();
            js("window.GV&&GV.setPolling(false)");
            moveTaskToBack(true);
        } else {
            openOverlaySettings();
            js("window.GV&&GV.nativeEvent('overlay-permiso')");
        }
    }

    void openOverlaySettings() {
        if (Build.VERSION.SDK_INT < 23) return;
        try {
            Intent i = new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (RuntimeException e) {
            // Muchos TV no tienen esta pantalla; la interfaz muestra el comando adb.
        }
    }

    /** configChanges incluye uiMode: si cambia el modo oscuro del sistema, se avisa a la interfaz. */
    @Override
    public void onConfigurationChanged(Configuration cfg) {
        super.onConfigurationChanged(cfg);
        Boolean osc = Gluco.sistemaOscuro(this);
        js("window.GV&&GV.nativeEvent('modo-sistema'," + (osc == null ? "null" : osc.toString()) + ")");
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPip, Configuration cfg) {
        super.onPictureInPictureModeChanged(isInPip, cfg);
        if (inPip && !isInPip && !iniciada) Gluco.marcarPipCerrada(this);   // salió de PiP ya detenida: cerrada
        inPip = isInPip;
        pushCompact();
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPip) {
        super.onPictureInPictureModeChanged(isInPip);
        if (inPip && !isInPip && !iniciada) Gluco.marcarPipCerrada(this);
        inPip = isInPip;
        pushCompact();
    }

    void pushCompact() {
        js("window.GV&&GV.setCompact(" + inPip + ")");
    }

    void exitApp() {
        exiting = true;
        OverlayService.stop(this);
        updatePipParams();
        finishAndRemoveTask();
    }

    // ------------------------------------------------------------------
    // Teclas
    // ------------------------------------------------------------------
    @Override
    public void onBackPressed() {
        if (web == null) { super.onBackPressed(); return; }
        web.evaluateJavascript("(window.GV&&GV.back())?'1':'0'", new ValueCallback<String>() {
            @Override public void onReceiveValue(String v) {
                if (v != null && v.contains("1")) return;   // la interfaz cerró un diálogo
                if ("mini".equals(MiniPolicy.atras(Gluco.autoMini(MainActivity.this), configured()))) enterMiniMode();
                else MainActivity.super.onBackPressed();     // Android normal: al fondo o se cierra según el sistema
            }
        });
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_SETTINGS || keyCode == KeyEvent.KEYCODE_INFO) {
            js("window.GV&&GV.openMenu()");
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    // ------------------------------------------------------------------
    // Permisos
    // ------------------------------------------------------------------
    static final String KEY_NOTIF_DENEGADA = "notifDenegada";

    /** Ajustes de notificaciones de la app en el sistema (para activarlas después de rechazarlas). */
    void openNotificationSettings() {
        try {
            Intent i;
            if (Build.VERSION.SDK_INT >= 26) {
                i = new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName());
            } else {
                i = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()));
            }
            startActivity(i);
        } catch (RuntimeException ignored) {}
    }

    void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, REQ_NOTIF);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code != REQ_NOTIF) return;
        boolean granted = results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED;
        Gluco.state(this).putBool(KEY_NOTIF_DENEGADA, !granted);
        if (granted) {
            if (Gluco.state(this).getBool(GlucoseNotificationService.KEY_ENABLED, false)) GlucoseNotificationService.start(this);
        } else {
            // Rechazado: la notificación queda desactivada, sin volver a preguntar.
            Gluco.state(this).putBool(GlucoseNotificationService.KEY_ENABLED, false);
            GlucoseNotificationService.stop(this);
            js("window.GV&&GV.nativeEvent('notif-denegada')");
        }
    }

    // ------------------------------------------------------------------
    // Sonido del sistema para las alertas (si el equipo tiene el selector)
    // ------------------------------------------------------------------
    Intent intentSelector() {
        Intent i = new Intent(android.media.RingtoneManager.ACTION_RINGTONE_PICKER);
        i.putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TYPE, android.media.RingtoneManager.TYPE_ALARM | android.media.RingtoneManager.TYPE_NOTIFICATION);
        i.putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false);
        i.putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TITLE, "Sonido de las alertas");
        return i;
    }

    boolean hayselectorDeSonido() {
        return intentSelector().resolveActivity(getPackageManager()) != null;
    }

    void elegirSonidoSistema() {
        try {
            startActivityForResult(intentSelector(), REQ_SONIDO);
        } catch (RuntimeException e) {
            js("window.GV&&GV.nativeEvent('sonido-sistema',null)");
        }
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code != REQ_SONIDO) return;
        String nombre = null;
        if (result == RESULT_OK && data != null) {
            Uri u = data.getParcelableExtra(android.media.RingtoneManager.EXTRA_RINGTONE_PICKED_URI);
            if (u != null) {
                Gluco.configStore(this).put("alertSystemUri", u.toString());
                android.media.Ringtone r = android.media.RingtoneManager.getRingtone(this, u);
                nombre = r == null ? "Sonido del sistema" : r.getTitle(this);
            }
        }
        js("window.GV&&GV.nativeEvent('sonido-sistema'," + (nombre == null ? "null" : Json.write(nombre)) + ")");
    }

    // ------------------------------------------------------------------
    /** Ejecuta JS en la interfaz (desde cualquier hilo). */
    void js(final String code) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                if (web != null) web.evaluateJavascript(code, null);
            }
        });
    }
}
