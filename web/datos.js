/*
 * GlucoVista — módulo adaptador de datos.
 * ---------------------------------------------------------------------------
 * TODO acceso a datos y configuración de la interfaz pasa por el objeto `datos`.
 * La interfaz (app.js) no sabe de dónde vienen las lecturas.
 *
 * Contrato (todas las funciones devuelven Promise):
 *   datos.plataforma()            -> { platform, version, isTv, pip, miniMode, overlayPermission,
 *                                      notifSupported, notifEnabled, canExit, inPip }
 *   datos.leerConfig()            -> configuración con secretos enmascarados ("********")
 *   datos.guardarConfig(cambios)  -> { ok:true, config } | { ok:false, error }
 *                                    (contraseña vacía o "********" = no cambiar)
 *   datos.probarConfig(cambios)   -> Lectura (prueba la conexión sin guardar)
 *   datos.obtenerLectura(forzar)  -> Lectura
 *   datos.prefLocal(clave) / datos.guardarPrefLocal(clave, valor)   preferencias del equipo
 *   Acciones de plataforma (sin efecto si no existen): modoMiniatura(), abrirPermisoVentana(),
 *   notificacion(encendida), salir()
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

  // -------------------------------------------------------------------------
  // Implementación 1: puente nativo de la app Android (window.GlucoVistaAndroid)
  // -------------------------------------------------------------------------
  function crearNativa(puente) {
    var pendientes = {};
    var siguiente = 1;

    // El código nativo responde llamando a GVNativo.resolver(id, objeto).
    global.GVNativo = {
      resolver: function (id, valor) {
        var p = pendientes[id];
        if (!p) return;
        delete pendientes[id];
        clearTimeout(p.t);
        p.ok(typeof valor === 'string' ? JSON.parse(valor) : valor);
      }
    };

    function asincrona(llamar) {
      return new Promise(function (ok) {
        var id = 'p' + (siguiente++);
        pendientes[id] = {
          ok: ok,
          t: setTimeout(function () {
            delete pendientes[id];
            ok({ ok: false, error: 'La consulta tardó demasiado. Se reintentará.' });
          }, TIEMPO_MAX_MS)
        };
        try { llamar(id); } catch (e) {
          delete pendientes[id];
          ok({ ok: false, error: 'Error interno de la app.' });
        }
      });
    }

    function json(texto, porDefecto) {
      try { return texto ? JSON.parse(texto) : porDefecto; } catch (e) { return porDefecto; }
    }

    return {
      tipo: 'android',
      disponible: true,
      plataforma: function () { return Promise.resolve(json(puente.getPlatform(), {})); },
      leerConfig: function () { return Promise.resolve(json(puente.getConfig(), {})); },
      guardarConfig: function (c) {
        return Promise.resolve(json(puente.saveConfig(JSON.stringify(c)), { ok: false, error: 'No se pudo guardar.' }));
      },
      probarConfig: function (c) {
        return asincrona(function (id) { puente.testConfig(JSON.stringify(c), id); });
      },
      obtenerLectura: function (forzar) {
        return asincrona(function (id) { puente.requestReading(!!forzar, id); });
      },
      prefLocal: function (k) { return Promise.resolve(puente.uiGet(k)); },
      guardarPrefLocal: function (k, v) { puente.uiSet(k, v == null ? null : String(v)); return Promise.resolve(); },
      modoMiniatura: function () { puente.enterMiniMode(); },
      abrirPermisoVentana: function () { puente.openOverlaySettings(); },
      notificacion: function (on) { return Promise.resolve(puente.setNotification(!!on)); },
      salir: function () { puente.exitApp(); }
    };
  }

  // -------------------------------------------------------------------------
  // Implementación 2: HTTP (versión web / iPhone) — PENDIENTE
  // -------------------------------------------------------------------------
  // >>> HUECO PARA LA IMPLEMENTACIÓN HTTP FUTURA <<<
  // El backend todavía no está definido. Cuando exista, esta implementación debe
  // cumplir exactamente el mismo contrato de arriba, por ejemplo:
  //   obtenerLectura(forzar) -> GET  <api>/lectura?forzar=1      -> Lectura (JSON)
  //   leerConfig()           -> GET  <api>/config                -> config enmascarada
  //   guardarConfig(c)       -> POST <api>/config                -> { ok, config | error }
  //   probarConfig(c)        -> POST <api>/probar                -> Lectura
  //   prefLocal / guardarPrefLocal -> localStorage del navegador
  // y enviar la clave de acceso (si la hay) en una cabecera. Mientras tanto
  // responde "no disponible" y la interfaz muestra un aviso.
  function crearHttpPendiente() {
    var NO = 'La versión web de GlucoVista todavía no está disponible. Usa la app Android.';
    function prefs() { try { return global.localStorage; } catch (e) { return null; } }
    return {
      tipo: 'http',
      disponible: false,
      plataforma: function () {
        return Promise.resolve({ platform: 'web', version: '2.0.0', isTv: false, pip: false, miniMode: 'ninguno',
          overlayPermission: false, notifSupported: false, notifEnabled: false, canExit: false, inPip: false });
      },
      leerConfig: function () { return Promise.resolve({ configured: false }); },
      guardarConfig: function () { return Promise.resolve({ ok: false, error: NO }); },
      probarConfig: function () { return Promise.resolve({ ok: false, error: NO }); },
      obtenerLectura: function () { return Promise.resolve({ ok: false, error: NO }); },
      prefLocal: function (k) { var s = prefs(); return Promise.resolve(s ? s.getItem('gv.' + k) : null); },
      guardarPrefLocal: function (k, v) {
        var s = prefs();
        if (s) { if (v == null) s.removeItem('gv.' + k); else s.setItem('gv.' + k, String(v)); }
        return Promise.resolve();
      },
      modoMiniatura: function () {},
      abrirPermisoVentana: function () {},
      notificacion: function () { return Promise.resolve(false); },
      salir: function () {}
    };
  }

  global.datos = global.GlucoVistaAndroid ? crearNativa(global.GlucoVistaAndroid) : crearHttpPendiente();
})(window);
