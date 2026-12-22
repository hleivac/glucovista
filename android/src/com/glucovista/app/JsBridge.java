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

    private static String ok() { return "{\"ok\":true}"; }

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
            boolean otraCuenta = !cur.source.equals(next.source) || !cur.lluEmail.equalsIgnoreCase(next.lluEmail)
                    || !cur.lluRegion.equals(next.lluRegion) || !cur.lluPassword.equals(next.lluPassword)
                    || !cur.nsUrl.equals(next.nsUrl) || !cur.nsToken.equals(next.nsToken);
            next.save(Gluco.configStore(app));
            Map<String, Object> entrada = Json.obj(Json.tryParse(json));
            if (entrada != null && entrada.containsKey("autoMini")) Gluco.setAutoMini(app, Json.bool(entrada, "autoMini"));
            if (entrada != null && entrada.containsKey("updateMode")) Actualizador.setModo(app, Json.str(entrada, "updateMode"));
            if (otraCuenta) Gluco.borrarSesion(app);       // otra cuenta o fuente: fuera token y sesión
            boolean algunaAlerta = false;
            for (boolean b : next.alertOn) algunaAlerta |= b;
            if (algunaAlerta && !java.util.Arrays.equals(next.alertOn, cur.alertOn)) {
                act.runOnUiThread(new Runnable() { @Override public void run() { act.requestNotificationPermission(); } });
            }
            if (!next.alertScreenOff) AlertAlarmReceiver.cancelar(app);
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

    /** Pedidos de lectura en espera: si ya hay una consulta en curso no se crea otro hilo. */
    private final java.util.List<String> pendientes = new java.util.ArrayList<String>();
    private boolean leyendo;

    @JavascriptInterface
    public void requestReading(final boolean force, final String id) {
        synchronized (pendientes) {
            pendientes.add(id);
            if (leyendo) return;              // se responde con el resultado de la consulta en curso
            leyendo = true;
        }
        new Thread(new Runnable() {
            @Override public void run() {
                String json;
                try {
                    Settings s = Gluco.settings(app);
                    DataClient dc = Gluco.client(app);
                    Reading r = dc.read(s, force);
                    AlertManager.check(app, r);          // las alertas se deciden en el código nativo
                    json = r.toJson(dc.now(), s.staleMin);
                } catch (Throwable t) {
                    json = err("Error inesperado al leer los datos.");
                }
                java.util.List<String> ids;
                synchronized (pendientes) {
                    ids = new java.util.ArrayList<String>(pendientes);
                    pendientes.clear();
                    leyendo = false;
                }
                for (String i : ids) resolve(i, json);
            }
        }, "gv-lectura").start();
    }

    @JavascriptInterface
    public void testConfig(final String json, final String id) {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    // merged() borra el secreto guardado si cambió el destino: nunca se envía a otro host.
                    Settings s = Gluco.settings(app).merged(Json.obj(Json.tryParse(json)));
                    String miss = s.missingForSource();
                    if (miss != null) { resolve(id, err(miss)); return; }
                    DataClient dc = Gluco.client(app);
                    Reading r = dc.test(s);
                    resolve(id, r.toJson(dc.now(), s.staleMin));
                } catch (GlucoException e) {
                    resolve(id, err(e.getMessage()));
                } catch (Throwable t) {
                    resolve(id, err("Error inesperado al probar la conexión."));
                }
            }
        }, "gv-prueba").start();
    }

    /** "Olvidar cuenta": borra credenciales y sesión; la interfaz vuelve al asistente. */
    @JavascriptInterface
    public String forgetAccount() {
        Settings s = Gluco.olvidarCuenta(app);
        GlucoseNotificationService.refresh(app);
        Map<String, Object> m = Json.map();
        m.put("ok", true);
        m.put("config", s.toPublicMap());
        return Json.write(m);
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
        m.put("notifPermission", MiniPolicy.permisoNotif(Build.VERSION.SDK_INT, Gluco.notifPermitida(app)));
        m.put("notifDenied", !tv && !Gluco.notifPermitida(app) && Gluco.state(app).getBool(MainActivity.KEY_NOTIF_DENEGADA, false));
        m.put("autoMini", Gluco.autoMini(app));
        m.put("autoMiniApagada250", Gluco.state(app).getBool(Gluco.KEY_AVISO_MINI_250, false));
        m.put("pipCerrada", Gluco.tomarPipCerrada(app));
        m.put("updateMode", Actualizador.automatico(app) ? "auto" : "manual");
        m.put("canInstall", Actualizador.puedeInstalar(app));
        android.util.DisplayMetrics dm = new android.util.DisplayMetrics();
        ((android.view.WindowManager) app.getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(dm);
        m.put("screenW", dm.widthPixels);
        m.put("screenH", dm.heightPixels);
        m.put("density", dm.density);
        m.put("canExit", true);
        m.put("inPip", act.inPip);
        m.put("systemDark", Gluco.sistemaOscuro(app));
        m.put("secretsLost", Gluco.configStore(app).secretosPerdidos());
        m.put("ringtonePicker", act.hayselectorDeSonido());
        m.put("screenOffAlerts", !tv);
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
                    if (Gluco.notifPermitida(act)) GlucoseNotificationService.start(act);
                    else act.requestNotificationPermission();   // se inicia al concederlo
                } else {
                    GlucoseNotificationService.stop(act);
                }
            }
        });
        return on;
    }

    /**
     * Fin del primer uso (aviso aceptado y cuenta conectada o DEMO elegida). En teléfonos/tablets
     * activa la notificación con la glucosa si el usuario nunca la configuró. Devuelve:
     * "nada" (TV o ya configurada), "activada", "explicar" (Android 13+: la interfaz explica antes
     * de pedir el permiso; no cambia nada) o "pedida" (confirmar=true: se pidió el permiso).
     */
    @JavascriptInterface
    public String finishFirstUse(final boolean confirmar) {
        Prefs st = Gluco.state(app);
        if (!MiniPolicy.notifAlTerminarPrimerUso(Gluco.isTv(app), st.getBoolOrNull(GlucoseNotificationService.KEY_ENABLED))) return "nada";
        if (Gluco.notifPermitida(app)) {
            st.putBool(GlucoseNotificationService.KEY_ENABLED, true);
            act.runOnUiThread(new Runnable() { @Override public void run() { GlucoseNotificationService.start(act); } });
            return "activada";
        }
        if (!confirmar) return "explicar";
        st.putBool(GlucoseNotificationService.KEY_ENABLED, true);   // si rechaza el permiso, vuelve a false
        act.runOnUiThread(new Runnable() { @Override public void run() { act.requestNotificationPermission(); } });
        return "pedida";
    }

    // ------------------------------------------------------------------ actualizaciones
    /** Busca una versión nueva en GitHub Releases (manual=false: regla de una vez al día). */
    @JavascriptInterface
    public void checkUpdate(final boolean manual, final String id) {
        new Thread(new Runnable() {
            @Override public void run() { resolve(id, Json.write(Actualizador.buscar(app, manual))); }
        }, "gv-actualizacion").start();
    }

    /** Versión nueva ya conocida (sin consultar la red), para el menú. */
    @JavascriptInterface
    public String getUpdateState() {
        Actualizacion.Info i = Actualizador.guardada(app);
        Map<String, Object> m = Actualizador.resultado(i != null ? Actualizacion.NUEVA : Actualizacion.OMITIDA, i);
        m.put("descargando", Actualizador.descargando);
        m.put("descargada", Actualizador.descargada(app) != null);
        return Json.write(m);
    }

    private volatile int ultimoPct = -1;

    /** «Descargar e instalar»: solo por pedido explícito del usuario. Progreso por eventos. */
    @JavascriptInterface
    public void downloadUpdate() {
        if (Actualizador.descargando) return;
        ultimoPct = -1;
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    java.io.File f = Actualizador.descargar(app, new Actualizador.Progreso() {
                        @Override public void avance(long bytes, long total) {
                            Actualizacion.Info i = Actualizador.guardada(app);
                            long t = total > 0 ? total : (i != null ? i.size : 0);
                            int pct = t > 0 ? (int) Math.min(100, bytes * 100 / t) : -1;
                            if (pct != ultimoPct) {
                                ultimoPct = pct;
                                act.js("window.GV&&GV.nativeEvent('upd-progreso'," + pct + "," + bytes + "," + t + ")");
                            }
                        }
                        @Override public boolean cancelado() { return Actualizador.cancelar; }
                    });
                    act.js("window.GV&&GV.nativeEvent('upd-verificada')");
                    instalarArchivo(f);
                } catch (Throwable e) {
                    String m = e.getMessage() == null ? "No se pudo descargar la actualización." : e.getMessage();
                    act.js("window.GV&&GV.nativeEvent('upd-error'," + Json.write(m) + ")");
                }
            }
        }, "gv-descarga").start();
    }

    private void instalarArchivo(java.io.File f) {
        try {
            String r = Actualizador.instalar(app, f);
            if ("permiso".equals(r)) act.js("window.GV&&GV.nativeEvent('upd-permiso'," + Gluco.isTv(app) + ")");
            else act.js("window.GV&&GV.nativeEvent('upd-instalacion','iniciada',null)");
        } catch (Throwable e) {
            String m = e.getMessage() == null ? "No se pudo instalar la actualización." : e.getMessage();
            act.js("window.GV&&GV.nativeEvent('upd-error'," + Json.write(m) + ")");
        }
    }

    @JavascriptInterface
    public void cancelUpdate() { Actualizador.cancelar = true; }

    /** Reintenta la instalación del archivo ya verificado (después de autorizar «Instalar apps desconocidas»). */
    @JavascriptInterface
    public void installUpdate() {
        new Thread(new Runnable() {
            @Override public void run() {
                java.io.File f = Actualizador.descargada(app);
                if (f == null) act.js("window.GV&&GV.nativeEvent('upd-error'," + Json.write("Vuelve a descargar la actualización.") + ")");
                else instalarArchivo(f);
            }
        }, "gv-instalar").start();
    }

    @JavascriptInterface
    public boolean openInstallSettings() {
        final boolean[] ok = {Build.VERSION.SDK_INT >= 26};
        act.runOnUiThread(new Runnable() { @Override public void run() { act.openInstallSettings(); } });
        return ok[0];
    }

    // ------------------------------------------------------------------ ventana flotante: probar en pantalla
    /** Muestra la ventana flotante real ~10 s con los ajustes de la vista previa. false si falta el permiso. */
    @JavascriptInterface
    public boolean previewFloating(String ajustesJson) {
        if (!Gluco.canOverlay(app)) return false;
        Map<String, Object> m = Json.obj(Json.tryParse(ajustesJson));
        if (m == null) return false;
        Map<String, Object> solo = Json.map();               // solo los ajustes de la ventana flotante
        for (String k : new String[]{"floatSize", "floatOpacity", "floatPos", "floatDx", "floatDy", "palette", "customColors", "highContrast", "units", "appearanceMode", "lightFrom", "lightTo"}) {
            if (m.containsKey(k)) solo.put(k, m.get(k));
        }
        OverlayService.probar(app, Json.write(solo));
        return true;
    }

    @JavascriptInterface
    public void stopFloatingPreview() { OverlayService.stop(app); }

    @JavascriptInterface
    public void openNotificationSettings() {
        act.runOnUiThread(new Runnable() { @Override public void run() { act.openNotificationSettings(); } });
    }

    @JavascriptInterface
    public void exitApp() {
        act.runOnUiThread(new Runnable() { @Override public void run() { act.exitApp(); } });
    }

    // ------------------------------------------------------------------ alertas
    @JavascriptInterface
    public String getAlertState() {
        return AlertManager.estadoJson(app);
    }

    @JavascriptInterface
    public void snoozeAlerts(int minutos) {
        AlertManager.silenciar(app, minutos);
    }

    @JavascriptInterface
    public void acknowledgeAlerts() {
        AlertManager.entendido(app);
    }

    @JavascriptInterface
    public void resumeAlerts() {
        AlertManager.reanudar(app);
    }

    @JavascriptInterface
    public void testAlertSound(String sonido, int volumen) {
        String son = sonido != null && Settings.SOUNDS.contains(sonido) ? sonido : "insistente";
        AlertSound.play(app, son, Math.max(0, Math.min(100, volumen)), Gluco.settings(app).alertSystemUri);
    }

    @JavascriptInterface
    public void stopAlertSound() {
        AlertSound.stop();
    }

    @JavascriptInterface
    public void pickSystemSound() {
        act.runOnUiThread(new Runnable() { @Override public void run() { act.elegirSonidoSistema(); } });
    }

    // ------------------------------------------------------------------
    // Familia: la persona principal (o todas las que sigue la cuenta de LibreLinkUp)
    // y hasta 4 sitios de Nightscout extra. Los tokens nunca vuelven a la interfaz.
    // ------------------------------------------------------------------
    /** Familia: solo las últimas 3 h y como mucho 36 puntos (minigráfico y variación), no el historial entero. */
    static void recortarHistoria(Map<String, Object> m, long now) {
        Object h = m.get("history");
        java.util.List<Object> out = new java.util.ArrayList<Object>();
        if (h instanceof java.util.List) {
            java.util.List<?> l = (java.util.List<?>) h;
            java.util.List<Object> rec = new java.util.ArrayList<Object>();
            for (Object o : l) {
                if (!(o instanceof Map)) continue;
                Object t = ((Map<?, ?>) o).get("t");
                if (t instanceof Number && ((Number) t).longValue() >= now - 3 * 3600) rec.add(o);
            }
            int paso = Math.max(1, (rec.size() + 35) / 36);
            for (int i = rec.size() - 1; i >= 0; i -= paso) out.add(0, rec.get(i));   // siempre queda el último
        }
        m.put("history", out);
    }

    @JavascriptInterface
    public void getFamily(final String id) {
        new Thread(new Runnable() {
            @Override public void run() {
                Map<String, Object> res = Json.map();
                try {
                    Settings s = Gluco.settings(app);
                    DataClient dc = Gluco.client(app);
                    long now = dc.now();
                    java.util.List<Object> out = new java.util.ArrayList<Object>();
                    String aviso = null;
                    if ("llu".equals(s.source) && s.missingForSource() == null) {
                        String actual = Gluco.sessionStore(app).get("llu.patient", "");
                        try {
                            for (LibreLinkUp.Persona p : dc.familiaLlu(s)) {
                                boolean principal = p.id.equals(actual);
                                if (principal && s.patientName.length() > 0) p.r.patient = s.patientName;
                                Map<String, Object> m = p.r.toMap(now, s.staleMin);
                                recortarHistoria(m, now);
                                m.put("id", p.id);
                                m.put("principal", principal);
                                out.add(m);
                            }
                        } catch (GlucoException e) {
                            aviso = e.getMessage();
                        } catch (Exception e) {
                            aviso = "No se pudo leer la lista de LibreLinkUp. Se reintentará.";
                        }
                    } else if (s.missingForSource() == null) {
                        Map<String, Object> m = dc.read(s, false).toMap(now, s.staleMin);
                        recortarHistoria(m, now);
                        m.put("principal", true);
                        out.add(m);
                    }
                    java.util.List<Familia.Persona> extra = Gluco.familia(app).lista();
                    for (int i = 0; i < extra.size(); i++) {
                        Familia.Persona p = extra.get(i);
                        Settings t = new Settings();
                        t.source = "ns"; t.nsUrl = p.url; t.nsToken = p.token;
                        Reading r = dc.leerOtra(t);
                        r.patient = p.nombre;
                        Map<String, Object> m = r.toMap(now, Settings.staleDefault("ns"));
                        recortarHistoria(m, now);
                        m.put("extra", i);
                        out.add(m);
                    }
                    res.put("ok", true);
                    res.put("personas", out);
                    res.put("aviso", aviso);
                } catch (Throwable t) {
                    res.put("ok", false);
                    res.put("error", "No se pudo leer la familia.");
                }
                resolve(id, Json.write(res));
            }
        }, "gv-familia").start();
    }

    /** Lista de personas extra (sin tokens). */
    @JavascriptInterface
    public String listFamily() {
        java.util.List<Object> out = new java.util.ArrayList<Object>();
        for (Familia.Persona p : Gluco.familia(app).lista()) {
            Map<String, Object> m = Json.map();
            m.put("nombre", p.nombre);
            m.put("url", p.url);
            m.put("hasToken", p.token.length() > 0);
            out.add(m);
        }
        return Json.write(out);
    }

    @JavascriptInterface
    public String addFamily(String nombre, String url, String token) {
        try {
            Gluco.familia(app).agregar(nombre, url, token);
            return ok();
        } catch (GlucoException e) {
            return err(e.getMessage());
        }
    }

    @JavascriptInterface
    public void removeFamily(int i) { Gluco.familia(app).quitar(i); }

    /**
     * Deja a una persona de LibreLinkUp en la pantalla principal. En un hilo propio: el cliente de
     * datos puede estar ocupado con una consulta y la interfaz no debe esperarla.
     * El «Nombre a mostrar» era de la persona anterior: se borra para no mostrarlo con otra.
     */
    @JavascriptInterface
    public void chooseFamily(final String pid, final String id) {
        new Thread(new Runnable() {
            @Override public void run() {
                String res;
                try {
                    Settings s = Gluco.settings(app);
                    if (!"llu".equals(s.source)) throw new GlucoException("Solo con LibreLinkUp.");
                    if (pid == null || pid.equals(Gluco.sessionStore(app).get("llu.patient", ""))) { resolve(id, ok()); return; }
                    if (s.patientName.length() > 0) {
                        Settings n = s.copy();
                        n.patientName = "";
                        n.save(Gluco.configStore(app));
                    }
                    Gluco.client(app).elegirLlu(pid);
                    Widgets.actualizar(app, null);
                    GlucoseNotificationService.refresh(app);
                    res = ok();
                } catch (GlucoException e) {
                    res = err(e.getMessage());
                } catch (Throwable t) {
                    res = err("No se pudo elegir a esa persona.");
                }
                resolve(id, res);
            }
        }, "gv-elegir").start();
    }

    /** Historial en este equipo: {"activo":bool}. */
    @JavascriptInterface
    public String getHistoryState() {
        return "{\"activo\":" + Gluco.historial(app).activo() + "}";
    }

    /** Encender o apagar el historial (apagar lo borra). */
    @JavascriptInterface
    public void setHistoryEnabled(boolean on) { Gluco.historial(app).activar(on); }

    @JavascriptInterface
    public void clearHistory() { Gluco.historial(app).borrar(); }

    /** Historial local: glucosa de las últimas `horas` (1..50) y reservorio de los últimos 3 días: {"glu":[[t,v]],"res":[[t,u]]}. */
    @JavascriptInterface
    public String getHistory(int horas) {
        try {
            int h = Math.max(1, Math.min(50, horas));
            Historial hi = Gluco.client(app).historial();
            if (hi == null) return "{\"glu\":[],\"res\":[]}";
            long ahora = System.currentTimeMillis() / 1000L;
            return Json.write(hi.mapa(ahora - h * 3600L, ahora - 3 * 86400L));   // reservorio: 3 días para el consumo
        } catch (Throwable t) {
            return "{\"glu\":[],\"res\":[]}";
        }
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
