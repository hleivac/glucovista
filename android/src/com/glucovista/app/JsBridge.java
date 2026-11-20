package com.glucovista.app;

import android.content.Context;
import android.os.Build;
import android.webkit.JavascriptInterface;

import java.util.Map;

/**
 * Puente JS <-> nativo ("GlucoVistaAndroid"). Las consultas de red son asíncronas:
 * la respuesta llega a window.GVNativo.resolver(id, json).
 * Contrato de lectura: ver Reading (el mismo que usará la futura versión web).
 */
public final class JsBridge {
    private final MainActivity act;
    private final Context app;

    JsBridge(MainActivity act) {
        this.act = act;
        this.app = act.getApplicationContext();
    }

    private void resolve(String id, String json) {
        act.js("window.GVNativo&&GVNativo.resolver(" + Json.write(id) + "," + json + ")");
    }

    private static String err(String msg) {
        Map<String, Object> m = Json.map();
        m.put("ok", false);
        m.put("error", msg);
        return Json.write(m);
    }

    // ------------------------------------------------------------------
    @JavascriptInterface
    public String getConfig() {
        return Json.write(Gluco.settings(app).toPublicMap());
    }

    @JavascriptInterface
    public String saveConfig(String json) {
        try {
            Settings cur = Gluco.settings(app);
            Settings next = cur.merged(Json.obj(Json.tryParse(json)));
            String miss = next.missingForSource();
            if (miss != null) return err(miss);
            next.save(Gluco.configStore(app));
            act.runOnUiThread(new Runnable() { @Override public void run() { act.updatePipParams(); } });
            GlucoseNotificationService.refresh(app);
            Map<String, Object> m = Json.map();
            m.put("ok", true);
            m.put("config", next.toPublicMap());
            return Json.write(m);
        } catch (GlucoException e) {
            return err(e.getMessage());
        }
    }

    @JavascriptInterface
    public void requestReading(final boolean force, final String id) {
        new Thread(new Runnable() {
            @Override public void run() {
                Settings s = Gluco.settings(app);
                DataClient dc = Gluco.client(app);
                Reading r = dc.read(s, force);
                resolve(id, r.toJson(dc.now(), s.staleMin));
            }
        }, "gv-lectura").start();
    }

    @JavascriptInterface
    public void testConfig(final String json, final String id) {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    Settings s = Gluco.settings(app).merged(Json.obj(Json.tryParse(json)));
                    String miss = s.missingForSource();
                    if (miss != null) { resolve(id, err(miss)); return; }
                    DataClient dc = Gluco.client(app);
                    Reading r = dc.test(s);
                    resolve(id, r.toJson(dc.now(), s.staleMin));
                } catch (GlucoException e) {
                    resolve(id, err(e.getMessage()));
                }
            }
        }, "gv-prueba").start();
    }

    @JavascriptInterface
    public String getPlatform() {
        Map<String, Object> m = Json.map();
        boolean tv = Gluco.isTv(app);
        m.put("platform", "android");
        m.put("version", Gluco.VERSION);
        m.put("sdk", Build.VERSION.SDK_INT);
        m.put("isTv", tv);
        m.put("pip", Gluco.usePip(app));
        m.put("pipFeature", Gluco.hasPipFeature(app));
        m.put("miniReason", MiniPolicy.reason(tv, Build.VERSION.SDK_INT, Gluco.hasPipFeature(app)));
        m.put("overlayPermission", Gluco.canOverlay(app));
        m.put("miniMode", Gluco.miniMode(app));
        m.put("notifSupported", !tv);
        m.put("notifEnabled", !tv && Gluco.state(app).getBool(GlucoseNotificationService.KEY_ENABLED, false));
        m.put("canExit", true);
        m.put("inPip", act.inPip);
        m.put("systemDark", Gluco.sistemaOscuro(app));
        return Json.write(m);
    }

    @JavascriptInterface
    public void enterMiniMode() {
        act.runOnUiThread(new Runnable() { @Override public void run() { act.enterMiniMode(); } });
    }

    @JavascriptInterface
    public void openOverlaySettings() {
        act.runOnUiThread(new Runnable() { @Override public void run() { act.openOverlaySettings(); } });
    }

    @JavascriptInterface
    public boolean setNotification(final boolean on) {
        if (Gluco.isTv(app)) return false;
        Gluco.state(app).putBool(GlucoseNotificationService.KEY_ENABLED, on);
        act.runOnUiThread(new Runnable() {
            @Override public void run() {
                if (on) {
                    act.requestNotificationPermission();
                    GlucoseNotificationService.start(act);
                } else {
                    GlucoseNotificationService.stop(act);
                }
            }
        });
        return on;
    }

    @JavascriptInterface
    public void exitApp() {
        act.runOnUiThread(new Runnable() { @Override public void run() { act.exitApp(); } });
    }

    @JavascriptInterface
    public String uiGet(String key) {
        if (key == null || !key.matches("^[a-zA-Z0-9_.-]{1,40}$")) return null;
        return Gluco.state(app).get("ui." + key, null);
    }

    @JavascriptInterface
    public void uiSet(String key, String value) {
        if (key == null || !key.matches("^[a-zA-Z0-9_.-]{1,40}$")) return;
        if (value != null && value.length() > 2000) return;
        Gluco.state(app).put("ui." + key, value);
    }
}
