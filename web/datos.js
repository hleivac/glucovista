/*
 * GlucoVista — módulo adaptador de datos (ES5, compatible con el WebView de Android 5.0).
 * ---------------------------------------------------------------------------
 * TODO acceso a datos y configuración de la interfaz pasa por el objeto `datos`.
 *
 * Contrato:
 *   Síncronos (el puente nativo responde al instante):
 *     datos.plataforma()           -> { platform, version, sdk, isTv, pip, pipFeature, miniMode,
 *                                       miniReason, overlayPermission, notifSupported, notifEnabled,
 *                                       canExit, inPip }
 *     datos.leerConfig()           -> configuración con secretos enmascarados ("********")
 *     datos.guardarConfig(cambios) -> { ok:true, config } | { ok:false, error }
 *     datos.olvidarCuenta()        -> { ok:true, config }  (borra credenciales y sesión)
 *                                     (contraseña vacía o "********" = no cambiar)
 *     datos.prefLocal(clave) / datos.guardarPrefLocal(clave, valor)
 *     datos.modoMiniatura(), datos.abrirPermisoVentana(), datos.notificacion(b), datos.salir()
 *     datos.estadoAlertas()        -> { activa: "ub"|"b"|"a"|"ua"|"sindatos"|"caida"|null, nombre, mensaje,
 *                                       color (rango para el color), silenciada, silenciadoHasta, repiteMin }
 *     datos.silenciarAlertas(min), datos.reanudarAlertas(), datos.entenderAlertas()
 *       («Entendido»: calla hasta que termine el episodio; urgente baja vuelve a sonar a los 30 min)
 *     datos.probarSonido(sonido, volumen), datos.pararSonido(), datos.elegirSonidoSistema()
 *     (las alertas se deciden y suenan en el código nativo; la interfaz solo las muestra)
 *     datos.historial(horas)       -> { glu: [[t, mg/dL]], res: [[t, U]] } (guardado en el equipo, hasta 50 h)
 *     datos.listaFamilia()         -> [ { nombre, url, hasToken } ] (personas extra de Nightscout)
 *     datos.agregarFamilia(nombre, url, token) -> { ok } | { ok:false, error }
 *     datos.quitarFamilia(i)
 *     datos.estadoHistorial() -> { activo }, datos.activarHistorial(b) (apagar borra), datos.borrarHistorial()
 *   Con callback (consultan la red; nunca bloquean la pantalla):
 *     datos.familia(function (r) { r.personas: [Lectura sin history + id?, principal?, extra?] })
 *     datos.elegirFamilia(idLibreLinkUp, function (r) { r.ok | r.error })
 *     datos.obtenerLectura(forzar, function (lectura) { ... })
 *     datos.probarConfig(cambios, function (lectura) { ... })
 *
 * Lectura (mismo JSON en Android y en la futura versión web):
 *   { ok, mgdl, trend (-3..3 | null), arrow, trendText, time (epoch s | null), ageMin,
 *     stale, patient, source ("llu"|"ns"|"demo"), sourceName, demo,
 *     history: [ {t, v} ], error (texto en español | null), fetchedAt, cached }
 *   Si ok=false pueden venir mgdl/time de la última lectura válida.
 */
(function (global) {
  'use strict';

  var TIEMPO_MAX_MS = 45000;

  function json(texto, porDefecto) {
    try { return texto ? JSON.parse(texto) : porDefecto; } catch (e) { return porDefecto; }
  }

  // -------------------------------------------------------------------------
  // Implementación 1: puente nativo de la app Android (window.GlucoVistaAndroid)
  // -------------------------------------------------------------------------
  function crearNativa(puente, tipo) {
    var pendientes = {};
    var siguiente = 1;

    // El código nativo responde llamando a GVNativo.resolver(id, objeto).
    global.GVNativo = {
      resolver: function (id, valor) {
        var p = pendientes[id];
        if (!p) return;
        delete pendientes[id];
        clearTimeout(p.t);
        p.cb(typeof valor === 'string' ? json(valor, { ok: false, error: 'Respuesta inválida.' }) : valor);
      }
    };

    function asincrona(llamar, cb) {
      var id = 'p' + (siguiente++);
      pendientes[id] = {
        cb: cb,
        t: setTimeout(function () {
          delete pendientes[id];
          cb({ ok: false, error: 'La consulta tardó demasiado. Se reintentará.' });
        }, TIEMPO_MAX_MS)
      };
      try {
        llamar(id);
      } catch (e) {
        clearTimeout(pendientes[id].t);
        delete pendientes[id];
        cb({ ok: false, error: 'Error interno de la app.' });
      }
    }

    return {
      tipo: tipo || 'android',
      disponible: true,
      plataforma: function () { return json(puente.getPlatform(), {}); },
      leerConfig: function () { return json(puente.getConfig(), {}); },
      guardarConfig: function (c) { return json(puente.saveConfig(JSON.stringify(c)), { ok: false, error: 'No se pudo guardar.' }); },
      olvidarCuenta: function () { return json(puente.forgetAccount(), { ok: false, error: 'No se pudo borrar la cuenta.' }); },
      probarConfig: function (c, cb) { asincrona(function (id) { puente.testConfig(JSON.stringify(c), id); }, cb); },
      obtenerLectura: function (forzar, cb) { asincrona(function (id) { puente.requestReading(!!forzar, id); }, cb); },
      prefLocal: function (k) { return puente.uiGet(k); },
      guardarPrefLocal: function (k, v) { puente.uiSet(k, v == null ? null : String(v)); },
      modoMiniatura: function () { puente.enterMiniMode(); },
      abrirPermisoVentana: function () { puente.openOverlaySettings(); },
      notificacion: function (on) { return !!puente.setNotification(!!on); },
      primerUsoTerminado: function (confirmar) { return String(puente.finishFirstUse(!!confirmar)); },
      abrirAjustesNotificaciones: function () { puente.openNotificationSettings(); },
      buscarActualizacion: function (manual, cb) { asincrona(function (id) { puente.checkUpdate(!!manual, id); }, cb); },
      estadoActualizacion: function () { return json(puente.getUpdateState(), {}); },
      descargarActualizacion: function () { puente.downloadUpdate(); },
      cancelarActualizacion: function () { puente.cancelUpdate(); },
      instalarActualizacion: function () { puente.installUpdate(); },
      abrirPermisoInstalar: function () { return !!puente.openInstallSettings(); },
      probarVentana: function (ap) { return !!puente.previewFloating(JSON.stringify(ap)); },
      terminarPruebaVentana: function () { puente.stopFloatingPreview(); },
      salir: function () { puente.exitApp(); },
      estadoAlertas: function () { return json(puente.getAlertState(), {}); },
      silenciarAlertas: function (min) { puente.snoozeAlerts(min | 0); },
      reanudarAlertas: function () { puente.resumeAlerts(); },
      entenderAlertas: function () { if (puente.acknowledgeAlerts) puente.acknowledgeAlerts(); },
      probarSonido: function (sonido, vol) { puente.testAlertSound(String(sonido), vol | 0); },
      pararSonido: function () { puente.stopAlertSound(); },
      elegirSonidoSistema: function () { puente.pickSystemSound(); },
      historial: function (h) { return puente.getHistory ? json(puente.getHistory(h | 0), null) : null; },
      familia: function (cb) {
        if (!puente.getFamily) { setTimeout(function () { cb({ ok: false, error: 'No disponible.' }); }, 0); return; }
        asincrona(function (id) { puente.getFamily(id); }, cb);
      },
      listaFamilia: function () { return puente.listFamily ? json(puente.listFamily(), []) : []; },
      agregarFamilia: function (n, u, t) { return json(puente.addFamily(String(n || ''), String(u || ''), String(t || '')), { ok: false, error: 'No se pudo agregar.' }); },
      quitarFamilia: function (i) { puente.removeFamily(i | 0); },
      elegirFamilia: function (pid, cb) { asincrona(function (id) { puente.chooseFamily(String(pid), id); }, cb); },
      estadoHistorial: function () { return puente.getHistoryState ? json(puente.getHistoryState(), { activo: true }) : { activo: true }; },
      activarHistorial: function (b) { puente.setHistoryEnabled(!!b); },
      borrarHistorial: function () { puente.clearHistory(); }
    };
  }

  // -------------------------------------------------------------------------
  // Implementación 2: HTTP (versión web / iPhone) — PENDIENTE
  // -------------------------------------------------------------------------
  // >>> HUECO PARA LA IMPLEMENTACIÓN HTTP FUTURA <<<
  // El backend todavía no está definido. Cuando exista, esta implementación debe cumplir
  // exactamente el mismo contrato de arriba, con XMLHttpRequest (disponible en todos los
  // navegadores), por ejemplo:
  //   obtenerLectura(forzar, cb) -> GET  <api>/lectura?forzar=1  -> cb(Lectura)
  //   probarConfig(c, cb)        -> POST <api>/probar            -> cb(Lectura)
  //   leerConfig / guardarConfig -> XMLHttpRequest síncrono o caché cargada al inicio
  //   prefLocal / guardarPrefLocal -> localStorage del navegador
  // y enviar la clave de acceso (si la hay) en una cabecera. Mientras tanto responde
  // "no disponible" y la interfaz muestra un aviso.
  function crearHttpPendiente() {
    var NO = 'La versión web de GlucoVista todavía no está disponible. Usa la app Android.';
    function almacen() { try { return global.localStorage; } catch (e) { return null; } }
    function noDisponible(c, cb) { setTimeout(function () { cb({ ok: false, error: NO }); }, 0); }
    return {
      tipo: 'http',
      disponible: false,
      plataforma: function () {
        return { platform: 'web', version: '2.6.0', isTv: false, pip: false, miniMode: 'ninguno',
          overlayPermission: false, notifSupported: false, notifEnabled: false, canExit: false, inPip: false };
      },
      leerConfig: function () { return { configured: false }; },
      guardarConfig: function () { return { ok: false, error: NO }; },
      olvidarCuenta: function () { return { ok: false, error: NO }; },
      probarConfig: noDisponible,
      obtenerLectura: noDisponible,
      prefLocal: function (k) { var s = almacen(); return s ? s.getItem('gv.' + k) : null; },
      guardarPrefLocal: function (k, v) {
        var s = almacen();
        if (!s) return;
        if (v == null) s.removeItem('gv.' + k); else s.setItem('gv.' + k, String(v));
      },
      modoMiniatura: function () {},
      abrirPermisoVentana: function () {},
      notificacion: function () { return false; },
      primerUsoTerminado: function () { return 'nada'; },
      abrirAjustesNotificaciones: function () {},
      buscarActualizacion: function (manual, cb) { setTimeout(function () { cb({ estado: 'omitida', mensaje: NO }); }, 0); },
      estadoActualizacion: function () { return {}; },
      descargarActualizacion: function () {},
      cancelarActualizacion: function () {},
      instalarActualizacion: function () {},
      abrirPermisoInstalar: function () { return false; },
      probarVentana: function () { return false; },
      terminarPruebaVentana: function () {},
      salir: function () {},
      estadoAlertas: function () { return {}; },
      silenciarAlertas: function () {},
      reanudarAlertas: function () {},
      entenderAlertas: function () {},
      probarSonido: function () {},
      pararSonido: function () {},
      elegirSonidoSistema: function () {},
      historial: function () { return null; },
      familia: noDisponible,
      listaFamilia: function () { return []; },
      agregarFamilia: function () { return { ok: false, error: NO }; },
      quitarFamilia: function () {},
      elegirFamilia: noDisponible,
      estadoHistorial: function () { return { activo: false }; },
      activarHistorial: function () {},
      borrarHistorial: function () {}
    };
  }

  // -------------------------------------------------------------------------
  // Implementación 3: app de iPhone (WKWebView). La app define window.GlucoVistaIOS antes de cargar
  // la página. WKWebView no tiene llamadas síncronas: cada método va como prompt("gv:{...}") y la
  // app responde al instante (WKUIDelegate). Las consultas de red responden después por
  // GVNativo.resolver, igual que en Android, así que se reusa crearNativa con este puente.
  // -------------------------------------------------------------------------
  var METODOS_IOS = ['getPlatform', 'getConfig', 'saveConfig', 'forgetAccount', 'testConfig', 'requestReading',
    'uiGet', 'uiSet', 'enterMiniMode', 'openOverlaySettings', 'setNotification', 'finishFirstUse',
    'openNotificationSettings', 'checkUpdate', 'getUpdateState', 'downloadUpdate', 'cancelUpdate', 'installUpdate',
    'openInstallSettings', 'previewFloating', 'stopFloatingPreview', 'exitApp', 'getAlertState', 'snoozeAlerts',
    'resumeAlerts', 'acknowledgeAlerts', 'testAlertSound', 'stopAlertSound', 'pickSystemSound', 'getHistory',
    'getFamily', 'listFamily', 'addFamily', 'removeFamily', 'chooseFamily', 'getHistoryState', 'setHistoryEnabled',
    'clearHistory'];
  function puenteIos() {
    var p = {};
    function metodo(nombre) {
      return function () {
        var args = Array.prototype.slice.call(arguments);
        var r = global.prompt('gv:' + JSON.stringify({ m: nombre, a: args }));
        return r === undefined ? null : r;
      };
    }
    for (var i = 0; i < METODOS_IOS.length; i++) p[METODOS_IOS[i]] = metodo(METODOS_IOS[i]);
    return p;
  }

  global.datos = global.GlucoVistaAndroid ? crearNativa(global.GlucoVistaAndroid)
    : global.GlucoVistaIOS ? crearNativa(puenteIos(), 'ios')
    : crearHttpPendiente();
})(window);
