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

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        Gluco.ensureChannels(this);
        final android.content.Context app = getApplicationContext();
        new Thread(new Runnable() {          // cifra credenciales en texto plano de versiones anteriores
            @Override public void run() { try { Gluco.migrarSecretos(app); } catch (Throwable ignored) {} }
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
            @Override public void onPageFinished(WebView v, String url) { pushCompact(); }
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
        OverlayService.stop(this);           // al volver a la app la ventana flotante desaparece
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
        if (exiting || !configured()) return;
        if (Gluco.usePip(this)) {
            if (Build.VERSION.SDK_INT < 31) enterPip();  // en 31+ entra solo (setAutoEnterEnabled)
        } else if (Gluco.canOverlay(this)) {
            showOverlay();
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (isChangingConfigurations()) return;
        if (!exiting && !inPip && configured() && !Gluco.usePip(this) && Gluco.canOverlay(this) && !OverlayService.running) {
            showOverlay();   // respaldo: p. ej. otra app pasó al frente sin onUserLeaveHint
        }
        if (!inPip && web != null) {
            js("window.GV&&GV.setPolling(false)");
            web.onPause();
            web.pauseTimers();
        }
    }

    @Override
    protected void onDestroy() {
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
            b.setAutoEnterEnabled(!exiting && configured());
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
        inPip = isInPip;
        pushCompact();
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPip) {
        super.onPictureInPictureModeChanged(isInPip);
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
                if (!configured()) { moveTaskToBack(true); return; }
                enterMiniMode();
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
        if (!granted) js("window.GV&&GV.nativeEvent('notif-denegada')");
        GlucoseNotificationService.start(this);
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
