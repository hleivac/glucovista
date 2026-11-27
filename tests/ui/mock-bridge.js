/*
 * Puente simulado SOLO PARA PRUEBAS de la interfaz en Chrome headless.
 * Imita window.GlucoVistaAndroid (mismos métodos y contrato JSON que JsBridge.java).
 * Se inyecta antes de cargar la página con window.__GV_MOCK = { ... }.
 */
(function () {
  var M = window.__GV_MOCK || {};
  var plat = Object.assign({ platform: 'android', version: '2.5.0', sdk: 30, pipFeature: false, systemDark: null, secretsLost: false, ringtonePicker: true, screenOffAlerts: false, isTv: true, pip: false,
    overlayPermission: false, miniMode: 'overlay-permiso', notifSupported: false, notifEnabled: false,
    canExit: true, inPip: false, notifPermission: 'no-hace-falta', notifDenied: false, autoMini: true, notifStored: null, updateMode: 'auto', canInstall: false }, M.plat || {});
  var cfg = Object.assign({ source: '', lluEmail: '', lluPassword: '', lluRegion: 'auto', nsUrl: '', nsToken: '',
    patientName: '', urgLow: 55, low: 70, high: 180, urgHigh: 250, staleMin: 5, nightMode: 'off',
    nightFrom: '22:00', nightTo: '07:00', nightLevel: 60, demoScenario: 'rango', timezone: '', burnIn: true, openOnBoot: false,
    appearanceMode: 'oscuro', lightFrom: '07:00', lightTo: '20:00', style: 'material', palette: 'estandar',
    customColors: '#FF4D6A,#FF9F45,#3DDC97,#FFD84D,#C48BFF', highContrast: false, numberSize: 'auto', units: 'mgdl', floatSize: 'mediano', floatOpacity: 72, floatPos: 'ar-izq', floatDx: -1, floatDy: -1, floatPosSet: false,
    alerts: { ub: { on: true, sound: 'insistente', repeat: 5 }, b: { on: false, sound: 'suave', repeat: 30 }, a: { on: false, sound: 'suave', repeat: 30 },
      ua: { on: false, sound: 'insistente', repeat: 30 }, sindatos: { on: false, sound: 'campana', repeat: 30 }, caida: { on: false, sound: 'caida', repeat: 30 } },
    alertNoDataMin: 20, alertVolume: 80, alertQuiet: false, alertQuietFrom: '23:00', alertQuietTo: '07:00', alertScreenOff: false, hasSystemSound: false, secretLost: false }, M.config || {});
  var ui = Object.assign({}, M.ui || {});
  var FLECHAS = { '-3': '⇊', '-2': '↓', '-1': '↘', '0': '→', '1': '↗', '2': '↑', '3': '⇈' };
  var TEXTOS = { '-3': 'bajando muy rápido', '-2': 'bajando', '-1': 'bajando lento', '0': 'estable', '1': 'subiendo lento', '2': 'subiendo', '3': 'subiendo muy rápido' };

  function publico() {
    var p = Object.assign({}, cfg);
    p.configured = ['llu', 'ns', 'demo'].indexOf(cfg.source) >= 0;
    p.hasLluPassword = !!cfg.lluPassword; p.lluPassword = cfg.lluPassword ? '********' : '';
    p.hasNsToken = !!cfg.nsToken; p.nsToken = cfg.nsToken ? '********' : '';
    return p;
  }

  function demo(sc, now) {
    var t = { rango: [112, 0], baja: [63, -1], urgbaja: [49, -2], alta: [214, 1], urgalta: [292, 2], sindatos: [131, 0] }[sc] || [112, 0];
    if (M.trend !== undefined) t[1] = M.trend;
    var last = now - (now % 60);
    if (sc === 'sindatos') last = now - 38 * 60;
    var cur = t[0], hist = [];
    for (var x = last - 12 * 3600; x < last; x += 300) {
      var h = x / 3600;
      var base = 132 + 48 * Math.sin(h / 24 * 2 * Math.PI * 2.3) + 18 * Math.sin(h * 1.7) + 6 * Math.sin(h * 7.1);
      var k = (last - x) / 5400, near = cur - t[1] * 7 * ((last - x) / 900);
      hist.push({ t: x, v: Math.round(Math.max(40, Math.min(400, k >= 1 ? base : base * k + near * (1 - k)))) });
    }
    hist.push({ t: last, v: cur });
    return { ok: true, mgdl: cur, trend: t[1], arrow: FLECHAS[t[1]], trendText: TEXTOS[t[1]], time: last,
      ageMin: Math.floor((now - last) / 60), stale: (now - last) > cfg.staleMin * 60, patient: 'Paciente de prueba',
      source: 'demo', sourceName: 'DEMO', demo: true, history: hist, error: null, fetchedAt: now, cached: false };
  }

  function lectura() {
    var now = Math.floor(Date.now() / 1000);
    if (M.lecturaFija) { var f = Object.assign({ source: cfg.source, history: [] }, M.lecturaFija); f.time = now + (f.dt || 0); return f; }
    if (M.lectura === 'error-sin-datos') return { ok: false, error: 'Sin conexión: no se encontró el servidor. Se reintentará.', source: cfg.source, history: [] };
    var r = demo(cfg.source === 'demo' ? cfg.demoScenario : (M.escenario || 'rango'), now);
    if (cfg.source !== 'demo') { r.source = cfg.source; r.sourceName = cfg.source === 'llu' ? 'LibreLinkUp' : 'Nightscout'; r.demo = false; r.patient = 'Ana Rojas'; }
    if (cfg.patientName) r.patient = cfg.patientName;
    if (M.lectura === 'error-transitorio') { r.ok = false; r.error = 'El servidor tardó demasiado en responder. Se reintentará.'; }
    return r;
  }

  function responder(id, obj) { setTimeout(function () { window.GVNativo && GVNativo.resolver(id, obj); }, 60); }

  window.__mockLlamadas = [];
  var alerta = M.alerta ? Object.assign({ silenciada: false, silenciadoHasta: 0, repiteMin: 5 }, M.alerta) : {};
  window.GlucoVistaAndroid = {
    getConfig: function () { return JSON.stringify(publico()); },
    saveConfig: function (j) {
      var c = JSON.parse(j);
      ['lluPassword', 'nsToken'].forEach(function (k) { if (c[k] === '' || c[k] === '********') delete c[k]; });
      if (c.customColors != null && !/^(#[0-9A-Fa-f]{6},){4}#[0-9A-Fa-f]{6}$/.test(c.customColors)) return JSON.stringify({ ok: false, error: 'Colores inválidos' });
      if (c.alerts) { Object.keys(c.alerts).forEach(function (k) { cfg.alerts[k] = Object.assign({}, cfg.alerts[k], c.alerts[k]); }); delete c.alerts; }
      if (c.updateMode) { plat.updateMode = c.updateMode; window.__mockLlamadas.push('updateMode:' + c.updateMode); delete c.updateMode; }
      if (c.autoMini != null) { plat.autoMini = !!c.autoMini; window.__mockLlamadas.push('autoMini:' + plat.autoMini); delete c.autoMini; }
      Object.assign(cfg, c);
      window.__mockLlamadas.push('saveConfig');
      return JSON.stringify({ ok: true, config: publico() });
    },
    requestReading: function (force, id) { window.__mockLlamadas.push('requestReading'); responder(id, lectura()); },
    testConfig: function (j, id) {
      var c = JSON.parse(j);
      if (c.source === 'llu' && c.lluPassword === 'mala') return responder(id, { ok: false, error: 'LibreLinkUp no aceptó el ingreso: revisa el correo y la contraseña de la cuenta seguidora.' });
      var r = lectura(); r.patient = 'Ana Rojas'; responder(id, r);
    },
    getPlatform: function () { var j = JSON.stringify(plat); plat.pipCerrada = false; return j; },
    forgetAccount: function () {
      window.__mockLlamadas.push('forgetAccount');
      Object.assign(cfg, { source: '', lluEmail: '', lluPassword: '', lluRegion: 'auto', nsUrl: '', nsToken: '', patientName: '' });
      return JSON.stringify({ ok: true, config: publico() });
    },
    enterMiniMode: function () {
      window.__mockLlamadas.push('enterMiniMode');
      if (plat.miniMode === 'overlay-permiso') setTimeout(function () { GV.nativeEvent('overlay-permiso'); }, 10);
    },
    openOverlaySettings: function () { window.__mockLlamadas.push('openOverlaySettings'); },
    setNotification: function (on) { plat.notifEnabled = !!on; plat.notifStored = !!on; window.__mockLlamadas.push('notif:' + !!on); return !!on; },
    finishFirstUse: function (confirmar) {
      // Igual que JsBridge.finishFirstUse + MiniPolicy.notifAlTerminarPrimerUso
      window.__mockLlamadas.push('finishFirstUse:' + !!confirmar);
      if (plat.isTv || plat.notifStored != null) return 'nada';
      if (plat.notifPermission !== 'denegado') { plat.notifEnabled = true; plat.notifStored = true; return 'activada'; }
      if (!confirmar) return 'explicar';
      plat.notifStored = true;
      if (M.permisoNotif === 'rechazar') {
        setTimeout(function () { plat.notifEnabled = false; plat.notifStored = false; plat.notifDenied = true; GV.nativeEvent('notif-denegada'); }, 30);
      } else { plat.notifEnabled = true; plat.notifPermission = 'concedido'; }
      return 'pedida';
    },
    // Actualizaciones (mismo contrato que JsBridge/Actualizador)
    checkUpdate: function (manual, id) {
      window.__mockLlamadas.push('checkUpdate:' + !!manual);
      var NUEVA = { versionCode: 29, versionName: '2.5.1', size: 262144, minSdk: 21, notas: 'Correcciones en la ventana flotante y textos más claros en Ajustes.' };
      var r = { omitida: { estado: 'omitida', mensaje: '' },
        privado: { estado: 'no-publicado', mensaje: 'Las actualizaciones desde la app estarán disponibles cuando el proyecto se publique.' },
        aldia: { estado: 'al-dia', mensaje: 'Tienes la última versión.' },
        sinred: { estado: 'sin-red', mensaje: 'Sin conexión: no se pudo consultar GitHub.' },
        nueva: { estado: 'nueva', mensaje: 'Versión 2.5.1 disponible.', info: NUEVA } }[M.act || 'privado'];
      if (!manual && r.estado !== 'nueva') r = { estado: 'omitida', mensaje: '' };   // la automática calla
      responder(id, r);
    },
    getUpdateState: function () {
      return JSON.stringify(M.act === 'nueva' ? { estado: 'nueva', mensaje: 'Versión 2.5.1 disponible.', descargando: false,
        info: { versionCode: 29, versionName: '2.5.1', size: 262144, minSdk: 21, notas: 'Correcciones en la ventana flotante y textos más claros en Ajustes.' } } : { estado: 'omitida' });
    },
    downloadUpdate: function () {
      window.__mockLlamadas.push('downloadUpdate');
      var total = 262144, pasos = M.actDescarga === 'progreso' ? [0, 18, 42] : [0, 30, 60, 100];
      pasos.forEach(function (p, i) { setTimeout(function () { GV.nativeEvent('upd-progreso', p, Math.round(total * p / 100), total); }, 40 * (i + 1)); });
      if (M.actDescarga === 'progreso') return;
      setTimeout(function () {
        GV.nativeEvent('upd-verificada');
        if (M.actDescarga === 'permiso') GV.nativeEvent('upd-permiso', plat.isTv);
        else GV.nativeEvent('upd-instalacion', 'iniciada', null);
      }, 40 * (pasos.length + 2));
    },
    cancelUpdate: function () { window.__mockLlamadas.push('cancelUpdate'); setTimeout(function () { GV.nativeEvent('upd-error', 'Descarga cancelada.'); }, 30); },
    installUpdate: function () { window.__mockLlamadas.push('installUpdate'); setTimeout(function () { GV.nativeEvent('upd-instalacion', 'iniciada', null); }, 30); },
    openInstallSettings: function () { window.__mockLlamadas.push('openInstallSettings'); return !plat.isTv; },
    previewFloating: function (j) {
      window.__mockLlamadas.push('previewFloating');
      if (!plat.overlayPermission) return false;
      window.__ultimaPrueba = JSON.parse(j);
      return true;
    },
    stopFloatingPreview: function () { window.__mockLlamadas.push('stopFloatingPreview'); },
    openNotificationSettings: function () { window.__mockLlamadas.push('openNotificationSettings'); },
    exitApp: function () { window.__mockLlamadas.push('exitApp'); },
    uiGet: function (k) { return ui[k] == null ? null : ui[k]; },
    getAlertState: function () { return JSON.stringify(alerta); },
    snoozeAlerts: function (min) {
      window.__mockLlamadas.push('snooze:' + min);
      if (alerta.activa) { alerta.silenciada = true; alerta.silenciadoHasta = Math.floor(Date.now() / 1000) + min * 60; }
    },
    acknowledgeAlerts: function () {
      window.__mockLlamadas.push('entendido');
      if (alerta.activa) { alerta.entendida = true; alerta.entendidaHasta = alerta.activa === 'ub' ? Math.floor(Date.now() / 1000) + 1800 : 0; }
    },
    resumeAlerts: function () { window.__mockLlamadas.push('resume'); alerta.silenciada = false; alerta.silenciadoHasta = 0; },
    testAlertSound: function (son, vol) { window.__mockLlamadas.push('probar:' + son + ':' + vol); },
    stopAlertSound: function () { window.__mockLlamadas.push('parar'); },
    pickSystemSound: function () { setTimeout(function () { GV.nativeEvent('sonido-sistema', 'Radar'); }, 30); },
    uiSet: function (k, v) { ui[k] = v; }
  };
})();
