/*
 * GlucoVista 2.0 — lógica de la interfaz.
 * Todo acceso a datos/configuración pasa por `datos` (datos.js).
 * Expone window.GV para el código nativo: back(), openMenu(), setCompact(b), setPolling(b), nativeEvent(n).
 */
(function () {
  'use strict';

  var VERSION = '2.0.0';
  var SONDEO_MS = 60000;
  var REDIBUJO_MS = 10000;

  var $ = function (id) { return document.getElementById(id); };
  var cuerpo = document.body;

  var E = {
    plat: {},
    config: null,
    lectura: null,      // última lectura con valor (vigente o no)
    error: null,        // último error (texto) si la última consulta falló
    consultado: false,  // ya hubo al menos una respuesta
    polling: true,
    pidiendo: false,
    pila: [],           // diálogos abiertos
    focoPrevio: [],
    horas: 3,
    asisFuente: null,
    ajFuente: null,
    sondeo: null
  };

  var NOMBRES_RANGO = { ub: 'URGENTE BAJA', b: 'BAJA', ok: 'EN RANGO', a: 'ALTA', ua: 'URGENTE ALTA' };
  var FUENTES = { llu: 'LibreLinkUp', ns: 'Nightscout', demo: 'DEMO' };
  var ESCENARIOS = [
    ['rango', 'En rango', 'ok'], ['baja', 'Baja', 'b'], ['urgbaja', 'Urgente baja', 'ub'],
    ['alta', 'Alta', 'a'], ['urgalta', 'Urgente alta', 'ua'], ['sindatos', 'Sin datos recientes', 'viejo'],
    ['ciclo', 'Ciclo (cambia cada minuto)', '']
  ];
  var REGIONES = [
    ['auto', 'Automática / Global'], ['la', 'Latinoamérica'], ['us', 'EE.UU.'], ['ca', 'Canadá'],
    ['eu', 'Europa'], ['eu2', 'Europa 2'], ['de', 'Alemania'], ['fr', 'Francia'],
    ['ap', 'Asia-Pacífico'], ['au', 'Australia'], ['ae', 'Emiratos Árabes'], ['jp', 'Japón']
  ];

  // ---------------------------------------------------------------------------
  // Utilidades
  // ---------------------------------------------------------------------------
  function ahora() { return Date.now() / 1000; }
  function esc(s) {
    return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
    });
  }
  function dos(n) { return (n < 10 ? '0' : '') + n; }
  function horaTxt(d) { return dos(d.getHours()) + ':' + dos(d.getMinutes()); }
  function cfg() { return E.config || {}; }
  function num(v, d) { var n = parseInt(v, 10); return isNaN(n) ? d : n; }

  function clasificar(v, c) {
    if (v <= c.urgLow) return 'ub';
    if (v < c.low) return 'b';
    if (v >= c.urgHigh) return 'ua';
    if (v > c.high) return 'a';
    return 'ok';
  }

  /** Minutos desde la lectura (piso); null si no hay hora o está muy en el futuro. */
  function edadMin(r, t) {
    if (!r || r.time == null) return null;
    var d = t - r.time;
    if (d < -600) return null;
    return Math.max(0, Math.floor(d / 60));
  }

  /** Reglas 1 y 2: vigente solo con valor, hora legible y no más de N minutos. */
  function vigente(r, c, t) {
    if (!r || r.mgdl == null || r.time == null) return false;
    var d = t - r.time;
    return d >= -600 && d <= num(c.staleMin, 5) * 60;
  }

  function textoEdad(m) {
    if (m == null) return 'hora desconocida';
    if (m <= 0) return 'ahora';
    if (m < 60) return 'hace ' + m + ' min';
    var h = Math.floor(m / 60), r = m % 60;
    if (h >= 48) return 'hace ' + Math.floor(h / 24) + ' días';
    return 'hace ' + h + ' h' + (r ? ' ' + r + ' min' : '');
  }

  function svgFlecha(t) {
    if (t == null || t < -3 || t > 3) return '';
    var una = function (dy) {
      return '<g transform="translate(0,' + dy + ')"><line x1="-40" y1="0" x2="12" y2="0" stroke="currentColor" stroke-width="15" stroke-linecap="round"/>' +
        '<polygon points="46,0 6,-27 6,27" fill="currentColor" stroke="currentColor" stroke-width="5" stroke-linejoin="round"/></g>';
    };
    var grados = { '-3': 90, '-2': 90, '-1': 45, '0': 0, '1': -45, '2': -90, '3': -90 }[String(t)];
    var cuerpoSvg = (t === 3 || t === -3) ? una(-21) + una(21) : una(0);
    return '<svg viewBox="-50 -50 100 100" aria-hidden="true"><g transform="rotate(' + grados + ')">' + cuerpoSvg + '</g></svg>';
  }

  function toast(txt, ms) {
    var t = $('toast');
    t.textContent = txt;
    t.hidden = false;
    clearTimeout(toast.t);
    toast.t = setTimeout(function () { t.hidden = true; }, ms || 3500);
  }

  // ---------------------------------------------------------------------------
  // Pantalla principal
  // ---------------------------------------------------------------------------
  /** Escala por tramos de la regla: cada rango tiene un alto visual fijo. */
  function escala(c) {
    var lim = [40, c.urgLow, c.low, c.high, c.urgHigh, 350];
    var peso = [12, 12, 38, 19, 19];
    return function (v) {
      v = Math.max(40, Math.min(350, v));
      var base = 0;
      for (var i = 0; i < 5; i++) {
        if (v <= lim[i + 1] || i === 4) {
          var f = (v - lim[i]) / Math.max(1, lim[i + 1] - lim[i]);
          return base + Math.max(0, Math.min(1, f)) * peso[i];
        }
        base += peso[i];
      }
      return 100;
    };
  }

  function pintarRegla(c, valor) {
    var r = $('regla'), s = escala(c);
    r.style.setProperty('--p1', s(c.urgLow) + '%');
    r.style.setProperty('--p2', s(c.low) + '%');
    r.style.setProperty('--p3', s(c.high) + '%');
    r.style.setProperty('--p4', s(c.urgHigh) + '%');
    $('et1').textContent = c.urgLow; $('et2').textContent = c.low;
    $('et3').textContent = c.high; $('et4').textContent = c.urgHigh;
    ['ub', 'b', 'ok', 'a', 'ua'].forEach(function (k, i) { r.style.setProperty('--f-' + k, [12, 12, 38, 19, 19][i]); });
    if (valor != null) r.style.setProperty('--pos', s(valor) + '%');
  }

  function pintarSpark(r, c, t) {
    var svg = $('spark');
    var pts = (r && r.history ? r.history : []).filter(function (p) { return p.t >= t - 3 * 3600 && p.t <= t + 600; });
    if (pts.length < 2) { svg.innerHTML = ''; return; }
    var t0 = t - 3 * 3600, maxV = 300;
    pts.forEach(function (p) { if (p.v > maxV) maxV = Math.min(450, p.v + 20); });
    var X = function (tt) { return ((tt - t0) / (3 * 3600)) * 600; };
    var Y = function (v) { return 100 - ((Math.max(40, Math.min(maxV, v)) - 40) / (maxV - 40)) * 100; };
    var h = '<rect class="banda" x="0" width="600" y="' + Y(c.high) + '" height="' + (Y(c.low) - Y(c.high)) + '"/>' +
      '<line class="lim" x1="0" x2="600" y1="' + Y(c.low) + '" y2="' + Y(c.low) + '"/>' +
      '<line class="lim" x1="0" x2="600" y1="' + Y(c.high) + '" y2="' + Y(c.high) + '"/>';
    var tramo = [], prev = null;
    var salida = function () { if (tramo.length > 1) h += '<polyline class="curva" points="' + tramo.join(' ') + '"/>'; tramo = []; };
    pts.forEach(function (p) {
      if (prev && p.t - prev.t > 25 * 60) salida();
      tramo.push(X(p.t).toFixed(1) + ',' + Y(p.v).toFixed(1));
      prev = p;
    });
    salida();
    svg.innerHTML = h;
  }

  function render() {
    var c = cfg(), r = E.lectura, t = ahora();
    var estado;
    if (!r || r.mgdl == null) estado = E.consultado ? 'vacio' : 'cargando';
    else if (!vigente(r, c, t)) estado = 'viejo';
    else estado = clasificar(r.mgdl, c);
    cuerpo.setAttribute('data-estado', estado);
    var normal = NOMBRES_RANGO[estado] != null;
    var m = edadMin(r, t);

    $('valor').textContent = r && r.mgdl != null ? r.mgdl : '---';
    $('flecha').innerHTML = normal ? svgFlecha(r.trend) : '';
    $('tendTxt').textContent = normal && r.trend != null ? r.trendText || '' : '';
    $('rango').textContent = normal ? NOMBRES_RANGO[estado] : (estado === 'cargando' ? 'Cargando…' : '');
    $('edad').textContent = normal ? textoEdad(m) : '';

    var aviso = '';
    var compacto = cuerpo.classList.contains('compacto') || window.innerHeight <= 260;
    if (estado === 'viejo' && compacto) aviso = 'SIN DATOS · ' + (m == null ? 'hora desconocida' : textoEdad(m));
    else if (estado === 'viejo') aviso = (m == null ? 'la hora de la última lectura no se pudo leer' : 'última lectura ' + textoEdad(m)) + ' · ' + r.mgdl + ' mg/dL';
    else if (estado === 'vacio') aviso = E.error || 'Esperando la primera lectura…';
    $('avisoViejoTxt').textContent = aviso;
    $('avisoViejo').querySelector('strong').textContent = estado === 'vacio' ? 'SIN DATOS' : 'SIN DATOS RECIENTES';

    $('paciente').textContent = c.patientName || (r && r.patient) || 'GlucoVista';
    var src = (r && r.source) || c.source || '';
    var chip = $('fuente');
    chip.textContent = src === 'demo' ? 'DEMO · datos simulados' : (FUENTES[src] || '');
    chip.className = 'chip-fuente' + (src === 'demo' ? ' demo' : '');

    var prob = $('problema');
    if (E.error && r && r.mgdl != null) {
      prob.textContent = '⚠ ' + E.error;
      prob.hidden = false;
    } else prob.hidden = true;

    if (c.urgLow != null) pintarRegla(c, normal ? r.mgdl : null);
    pintarSpark(r, c, t);
    document.title = normal ? r.mgdl + ' ' + (r.arrow || '') + ' · GlucoVista' : 'GlucoVista';
  }

  function tickReloj() {
    $('reloj').textContent = horaTxt(new Date());
    aplicarNoche();
  }

  function aplicarNoche() {
    var c = cfg(), on = false;
    if (c.nightMode === 'on') on = true;
    else if (c.nightMode === 'auto') {
      var d = new Date(), mins = d.getHours() * 60 + d.getMinutes();
      var a = minDe(c.nightFrom, 22 * 60), b = minDe(c.nightTo, 7 * 60);
      on = a <= b ? (mins >= a && mins < b) : (mins >= a || mins < b);
    }
    $('atenuar').style.opacity = on ? Math.min(0.9, num(c.nightLevel, 60) / 100) : 0;
  }
  function minDe(s, d) {
    var m = /^(\d{1,2}):(\d{2})$/.exec(s || '');
    return m ? parseInt(m[1], 10) * 60 + parseInt(m[2], 10) : d;
  }

  // ---------------------------------------------------------------------------
  // Datos
  // ---------------------------------------------------------------------------
  function pedir(forzar) {
    if (E.pidiendo || !cfg().configured) return Promise.resolve();
    E.pidiendo = true;
    return datos.obtenerLectura(!!forzar).then(function (r) {
      E.pidiendo = false;
      E.consultado = true;
      if (!r) r = { ok: false, error: 'Sin respuesta.' };
      if (r.mgdl != null) {
        // Regla 3: si falla, el nativo devuelve la última válida; igual la guardamos aquí.
        if (!E.lectura || r.ok || r.time == null || E.lectura.time == null || r.time >= E.lectura.time || r.source !== E.lectura.source) E.lectura = r;
      }
      E.error = r.ok ? null : (r.error || 'No se pudo leer la glucosa.');
      render();
    }, function () {
      E.pidiendo = false;
      E.consultado = true;
      E.error = 'No se pudo leer la glucosa.';
      render();
    });
  }

  function programarSondeo() {
    clearInterval(E.sondeo);
    E.sondeo = setInterval(function () { if (E.polling) pedir(false); }, SONDEO_MS);
  }

  function zonaHoraria() {
    try { return Intl.DateTimeFormat().resolvedOptions().timeZone || ''; } catch (e) { return ''; }
  }

  // ---------------------------------------------------------------------------
  // Diálogos y foco
  // ---------------------------------------------------------------------------
  function enfocables(cont) {
    var l = cont.querySelectorAll('button, input, select, [tabindex="0"]');
    var out = [];
    for (var i = 0; i < l.length; i++) {
      var e = l[i];
      if (e.disabled || e.hidden || e.offsetParent === null) continue;
      out.push(e);
    }
    return out;
  }

  function enfocar(e) {
    if (!e) return;
    try { e.focus({ preventScroll: false }); } catch (x) { e.focus(); }
    if (e.scrollIntoView) e.scrollIntoView({ block: 'nearest' });
  }

  function abrir(id, primero) {
    var capa = $('capa');
    capa.hidden = false;
    if (E.pila.length) {
      $(E.pila[E.pila.length - 1]).hidden = true;
    }
    E.focoPrevio.push(document.activeElement);
    E.pila.push(id);
    var d = $(id);
    d.hidden = false;
    d.scrollTop = 0;
    enfocar(primero || enfocables(d)[0]);
  }

  function cerrar() {
    var id = E.pila.pop();
    if (id) $(id).hidden = true;
    var prev = E.focoPrevio.pop();
    if (E.pila.length) {
      $(E.pila[E.pila.length - 1]).hidden = false;
      enfocar(prev && document.body.contains(prev) ? prev : enfocables($(E.pila[E.pila.length - 1]))[0]);
    } else {
      $('capa').hidden = true;
      enfocar($('btnMenu'));
    }
  }

  function cerrarTodo() {
    while (E.pila.length) cerrar();
  }

  function arriba() { return E.pila.length ? E.pila[E.pila.length - 1] : null; }

  /** Navegación espacial con flechas (control remoto). */
  function moverFoco(dir) {
    var cont = arriba() ? $(arriba()) : $('vista');
    var lista = enfocables(cont);
    if (!lista.length) return;
    var act = document.activeElement;
    if (lista.indexOf(act) < 0) { enfocar(lista[0]); return; }
    var a = act.getBoundingClientRect();
    var ax = a.left + a.width / 2, ay = a.top + a.height / 2;
    var mejor = null, mejorP = Infinity;
    lista.forEach(function (e) {
      if (e === act) return;
      var b = e.getBoundingClientRect();
      var bx = b.left + b.width / 2, by = b.top + b.height / 2;
      var prim, sec;
      if (dir === 'der') { if (b.left < a.right - 4 && bx <= ax + 4) return; prim = Math.max(0, b.left - a.right); sec = Math.abs(by - ay); if (bx <= ax) return; }
      else if (dir === 'izq') { if (bx >= ax - 4) return; prim = Math.max(0, a.left - b.right); sec = Math.abs(by - ay); }
      else if (dir === 'aba') { if (by <= ay + 4) return; prim = Math.max(0, b.top - a.bottom); sec = Math.abs(bx - ax); }
      else { if (by >= ay - 4) return; prim = Math.max(0, a.top - b.bottom); sec = Math.abs(bx - ax); }
      var p = prim + sec * 2.2;
      if (p < mejorP) { mejorP = p; mejor = e; }
    });
    if (mejor) enfocar(mejor);
  }

  // ---------------------------------------------------------------------------
  // Formularios de fuente (compartidos por el asistente y Ajustes)
  // ---------------------------------------------------------------------------
  function opciones(lista, actual) {
    return lista.map(function (o) {
      return '<option value="' + esc(o[0]) + '"' + (o[0] === actual ? ' selected' : '') + '>' + esc(o[1]) + '</option>';
    }).join('');
  }

  function camposFuente(fuente, cont, c, conNombre) {
    var h = '';
    if (fuente === 'llu') {
      h += '<label>Correo de la cuenta seguidora<input data-k="lluEmail" type="email" autocomplete="username" spellcheck="false" value="' + esc(c.lluEmail || '') + '" placeholder="seguidor@correo.cl"></label>';
      h += '<label>Contraseña<input data-k="lluPassword" type="password" autocomplete="current-password" value="" placeholder="' +
        (c.hasLluPassword ? '•••••••• guardada (déjala vacía para no cambiarla)' : 'Contraseña de LibreLinkUp') + '"></label>';
      h += '<label>Región<select data-k="lluRegion">' + opciones(REGIONES, c.lluRegion || 'auto') + '</select></label>';
      h += '<p class="ayuda">Usa una cuenta de <b>seguidor</b> de LibreLinkUp (la que recibe la invitación del paciente), no la cuenta principal del paciente.</p>';
    } else if (fuente === 'ns') {
      h += '<label>Dirección de Nightscout<input data-k="nsUrl" type="url" spellcheck="false" autocomplete="off" value="' + esc(c.nsUrl || '') + '" placeholder="https://mi-nightscout.ejemplo.cl"></label>';
      h += '<label>Token de lectura (opcional)<input data-k="nsToken" type="text" spellcheck="false" autocomplete="off" value="" placeholder="' +
        (c.hasNsToken ? '•••••••• guardado (déjalo vacío para no cambiarlo)' : 'lector-abc123…') + '"></label>';
      h += '<p class="ayuda">Puedes escribir la dirección con o sin https:// y con o sin «/» al final.</p>';
    } else if (fuente === 'demo') {
      h += '<label>Escenario<select data-k="demoScenario">' + opciones(ESCENARIOS, c.demoScenario || 'rango') + '</select></label>';
      h += '<p class="ayuda">Datos simulados. La pantalla muestra «DEMO» todo el tiempo.</p>';
    }
    if (conNombre) {
      h += '<label>Nombre a mostrar (opcional)<input data-k="patientName" type="text" maxlength="30" autocomplete="off" value="' + esc(c.patientName || '') + '" placeholder="Por ejemplo: Abuela Rosa"></label>';
    }
    cont.innerHTML = h;
  }

  function leerCampos(cont) {
    var o = {};
    var l = cont.querySelectorAll('[data-k]');
    for (var i = 0; i < l.length; i++) o[l[i].getAttribute('data-k')] = l[i].value;
    return o;
  }

  function mostrarResultado(el, tipo, html) {
    el.className = 'resultado ' + tipo;
    el.innerHTML = html;
    el.hidden = false;
  }

  // ---------------------------------------------------------------------------
  // Primer uso
  // ---------------------------------------------------------------------------
  function abrirAviso() {
    $('btnAvisoSalir').hidden = !E.plat.canExit;
    abrir('dlgAviso', $('btnAceptar'));
  }

  function abrirAsistente() {
    $('asisFuente').hidden = false;
    $('asisDatos').hidden = true;
    $('paso2').className = ''; $('paso3').className = '';
    abrir('dlgAsistente');
  }

  function asistenteDatos(fuente) {
    E.asisFuente = fuente;
    $('asisFuente').hidden = true;
    $('asisDatos').hidden = false;
    $('paso2').className = 'on';
    $('tAsisDatos').textContent = 'Conectar ' + FUENTES[fuente];
    $('asisResultado').hidden = true;
    camposFuente(fuente, $('asisCampos'), cfg(), true);
    $('btnConectar').disabled = false;
    $('btnConectar').textContent = 'Probar y conectar';
    enfocar(enfocables($('asisCampos'))[0]);
  }

  function asistenteAtras() {
    if (!$('asisDatos').hidden) {
      $('asisDatos').hidden = true;
      $('asisFuente').hidden = false;
      $('paso2').className = '';
      enfocar(document.querySelector('#asisFuente [data-fuente="' + (E.asisFuente || 'llu') + '"]'));
      return true;
    }
    return false;
  }

  function guardarYEmpezar(cambios, el) {
    return datos.guardarConfig(cambios).then(function (res) {
      if (!res || !res.ok) {
        if (el) mostrarResultado(el, 'error', esc((res && res.error) || 'No se pudo guardar.'));
        else toast((res && res.error) || 'No se pudo guardar.');
        return false;
      }
      E.config = res.config;
      E.lectura = null;
      E.error = null;
      E.consultado = false;
      cerrarTodo();
      render();
      pedir(true);
      programarSondeo();
      return true;
    });
  }

  function asistenteConectar() {
    var btn = $('btnConectar'), el = $('asisResultado');
    var cambios = leerCampos($('asisCampos'));
    cambios.source = E.asisFuente;
    cambios.timezone = zonaHoraria();
    if (E.asisFuente === 'llu' && !cfg().hasLluPassword && !cambios.lluPassword) {
      mostrarResultado(el, 'error', 'Escribe la contraseña de LibreLinkUp.');
      return;
    }
    btn.disabled = true;
    btn.textContent = 'Probando…';
    mostrarResultado(el, 'info', 'Conectando con ' + esc(FUENTES[E.asisFuente]) + '…');
    datos.probarConfig(cambios).then(function (r) {
      if (!r || !r.ok) {
        btn.disabled = false;
        btn.textContent = 'Probar y conectar';
        mostrarResultado(el, 'error', esc((r && r.error) || 'No se pudo conectar.'));
        enfocar(btn);
        return;
      }
      $('paso3').className = 'on';
      mostrarResultado(el, 'ok', '✓ Conectado' + (r.patient ? ' a <b>' + esc(r.patient) + '</b>' : '') +
        (r.mgdl != null ? '. Última lectura: <b>' + r.mgdl + ' mg/dL</b> (' + textoEdad(edadMin(r, ahora())) + ').' : '.'));
      btn.textContent = 'Guardando…';
      setTimeout(function () {
        guardarYEmpezar(cambios, el).then(function (ok) {
          if (!ok) { btn.disabled = false; btn.textContent = 'Probar y conectar'; }
        });
      }, 1200);
    });
  }

  // ---------------------------------------------------------------------------
  // Menú
  // ---------------------------------------------------------------------------
  function abrirMenu() {
    if (!cfg().configured || cuerpo.classList.contains('compacto')) return;
    if (arriba() === 'dlgMenu') return;
    cerrarTodo();
    datos.plataforma().then(function (p) {
      E.plat = p || {};
      var android = E.plat.platform === 'android';
      var mini = { pip: 'Picture-in-Picture disponible en este equipo', overlay: 'Ventana flotante (este equipo no tiene PiP)',
        'overlay-permiso': 'Ventana flotante: falta el permiso «Mostrar sobre otras apps»' }[E.plat.miniMode] || '';
      $('itemMini').hidden = !android;
      $('miniSub').textContent = mini;
      $('itemNotif').hidden = !E.plat.notifSupported;
      $('notifSub').textContent = E.plat.notifEnabled ? 'Activada · toca para apagar' : 'Desactivada · toca para encender';
      $('itemNotif').classList.toggle('activo', !!E.plat.notifEnabled);
      $('itemEscenario').hidden = cfg().source !== 'demo';
      var esc0 = ESCENARIOS.filter(function (e) { return e[0] === cfg().demoScenario; })[0];
      $('escSub').textContent = esc0 ? esc0[1] : '';
      $('itemSalir').hidden = !E.plat.canExit;
      var r = E.lectura;
      $('actSub').textContent = r && r.fetchedAt ? 'Última consulta: ' + horaTxt(new Date(r.fetchedAt * 1000)) : 'Pedir una lectura nueva';
      abrir('dlgMenu');
    });
  }

  function accionMenu(a) {
    if (a === 'grafico') { abrir('dlgGrafico', document.querySelector('#segHoras [data-horas="' + E.horas + '"]')); dibujarGrafico(); }
    else if (a === 'ajustes') abrirAjustes();
    else if (a === 'mini') { cerrarTodo(); datos.modoMiniatura(); }
    else if (a === 'notif') {
      var nuevo = !E.plat.notifEnabled;
      datos.notificacion(nuevo).then(function () {
        E.plat.notifEnabled = nuevo;
        $('notifSub').textContent = nuevo ? 'Activada · toca para apagar' : 'Desactivada · toca para encender';
        $('itemNotif').classList.toggle('activo', nuevo);
        toast(nuevo ? 'Notificación con la glucosa activada' : 'Notificación desactivada');
      });
    }
    else if (a === 'escenario') abrirEscenarios();
    else if (a === 'actualizar') { cerrarTodo(); toast('Actualizando…', 1500); pedir(true); }
    else if (a === 'acerca') { $('version').textContent = 'v' + VERSION; abrir('dlgAcerca'); }
    else if (a === 'salir') datos.salir();
  }

  function abrirEscenarios() {
    var cont = $('escItems');
    cont.innerHTML = ESCENARIOS.map(function (e) {
      var color = e[2] ? 'var(--r-' + (e[2] === 'viejo' ? 'viejo' : e[2]) + ')' : 'linear-gradient(90deg,var(--r-ub),var(--r-ok),var(--r-ua))';
      return '<button class="item' + (e[0] === cfg().demoScenario ? ' activo' : '') + '" type="button" data-esc="' + e[0] + '">' +
        '<span class="i-tit"><span class="muestra" style="background:' + color + '"></span>' + esc(e[1]) + '</span></button>';
    }).join('');
    abrir('dlgEscenario', cont.querySelector('.activo'));
  }

  // ---------------------------------------------------------------------------
  // Ajustes
  // ---------------------------------------------------------------------------
  function llenarHoras(sel, actual) {
    var h = '';
    for (var i = 0; i < 24; i++) {
      var v = dos(i) + ':00';
      h += '<option value="' + v + '"' + (v === actual ? ' selected' : '') + '>' + v + '</option>';
    }
    if (actual && !/:00$/.test(actual)) h += '<option value="' + esc(actual) + '" selected>' + esc(actual) + '</option>';
    sel.innerHTML = h;
  }

  function elegirFuenteAjustes(f) {
    E.ajFuente = f;
    var segs = document.querySelectorAll('#segFuente .seg');
    for (var i = 0; i < segs.length; i++) segs[i].classList.toggle('on', segs[i].getAttribute('data-fuente') === f);
    camposFuente(f, $('ajCampos'), cfg(), false);
  }

  function abrirAjustes() {
    var c = cfg();
    elegirFuenteAjustes(c.source || 'llu');
    $('ajNombre').value = c.patientName || '';
    $('ajViejo').value = c.staleMin;
    $('ajUB').value = c.urgLow; $('ajB').value = c.low; $('ajA').value = c.high; $('ajUA').value = c.urgHigh;
    $('ajNoche').value = c.nightMode || 'off';
    llenarHoras($('ajDesde'), c.nightFrom || '22:00');
    llenarHoras($('ajHasta'), c.nightTo || '07:00');
    var nivel = String(c.nightLevel || 60);
    var sel = $('ajNivel');
    if (!sel.querySelector('option[value="' + nivel + '"]')) sel.insertAdjacentHTML('beforeend', '<option value="' + nivel + '">' + nivel + ' %</option>');
    sel.value = nivel;
    $('ajResultado').hidden = true;
    $('btnGuardar').disabled = false;
    abrir('dlgAjustes', document.querySelector('#segFuente .seg.on'));
  }

  function guardarAjustes() {
    var c = cfg(), el = $('ajResultado'), btn = $('btnGuardar');
    var cambios = leerCampos($('ajCampos'));
    cambios.source = E.ajFuente;
    cambios.patientName = $('ajNombre').value;
    cambios.staleMin = num($('ajViejo').value, c.staleMin);
    cambios.urgLow = num($('ajUB').value, c.urgLow);
    cambios.low = num($('ajB').value, c.low);
    cambios.high = num($('ajA').value, c.high);
    cambios.urgHigh = num($('ajUA').value, c.urgHigh);
    cambios.nightMode = $('ajNoche').value;
    cambios.nightFrom = $('ajDesde').value;
    cambios.nightTo = $('ajHasta').value;
    cambios.nightLevel = num($('ajNivel').value, 60);
    cambios.timezone = zonaHoraria();
    if (!(cambios.urgLow < cambios.low && cambios.low < cambios.high && cambios.high < cambios.urgHigh)) {
      mostrarResultado(el, 'error', 'Los rangos deben cumplir: urgente baja &lt; baja &lt; alta &lt; urgente alta.');
      return;
    }
    if (cambios.staleMin < 1 || cambios.staleMin > 60) {
      mostrarResultado(el, 'error', 'Los minutos para considerar el dato viejo deben estar entre 1 y 60.');
      return;
    }
    // ¿Cambió la conexión? Entonces se valida antes de guardar.
    var f = cambios.source, probar = f !== c.source;
    if (f === 'llu') probar = probar || cambios.lluEmail !== c.lluEmail || cambios.lluRegion !== c.lluRegion || !!cambios.lluPassword;
    if (f === 'ns') probar = probar || cambios.nsUrl !== c.nsUrl || !!cambios.nsToken;
    if (f === 'demo') probar = false;
    btn.disabled = true;
    var seguir = function () {
      datos.guardarConfig(cambios).then(function (res) {
        btn.disabled = false;
        if (!res || !res.ok) { mostrarResultado(el, 'error', esc((res && res.error) || 'No se pudo guardar.')); return; }
        var cambioFuente = res.config.source !== c.source || probar || res.config.demoScenario !== c.demoScenario;
        E.config = res.config;
        if (cambioFuente) { E.lectura = null; E.error = null; E.consultado = false; }
        cerrarTodo();
        render();
        aplicarNoche();
        toast('Ajustes guardados');
        pedir(cambioFuente);
      });
    };
    if (!probar) { seguir(); return; }
    mostrarResultado(el, 'info', 'Probando la conexión con ' + esc(FUENTES[f]) + '…');
    datos.probarConfig(cambios).then(function (r) {
      if (!r || !r.ok) {
        btn.disabled = false;
        mostrarResultado(el, 'error', 'No se guardó: ' + esc((r && r.error) || 'no se pudo conectar.'));
        enfocar(btn);
        return;
      }
      seguir();
    });
  }

  // ---------------------------------------------------------------------------
  // Gráfico
  // ---------------------------------------------------------------------------
  function dibujarGrafico() {
    var c = cfg(), r = E.lectura, t = ahora(), horas = E.horas;
    var segs = document.querySelectorAll('#segHoras .seg');
    for (var i = 0; i < segs.length; i++) segs[i].classList.toggle('on', +segs[i].getAttribute('data-horas') === horas);
    var svg = $('grafico'), caja = svg.getBoundingClientRect();
    var H = 420, L = 64, R = 16, T = 14, B = 44;
    var W = caja.width > 0 && caja.height > 0 ? Math.max(500, Math.round(H * caja.width / caja.height)) : 1000;
    svg.setAttribute('viewBox', '0 0 ' + W + ' ' + H);
    var t0 = t - horas * 3600;
    var pts = (r && r.history ? r.history : []).filter(function (p) { return p.t >= t0 && p.t <= t + 600; });
    var maxV = 300;
    pts.forEach(function (p) { if (p.v + 20 > maxV) maxV = Math.min(450, p.v + 20); });
    var X = function (tt) { return L + ((tt - t0) / (horas * 3600)) * (W - L - R); };
    var Y = function (v) { return T + (1 - (Math.max(40, Math.min(maxV, v)) - 40) / (maxV - 40)) * (H - T - B); };
    var h = '';
    var bandas = [['b-ub', 40, c.urgLow], ['b-b', c.urgLow, c.low], ['b-ok', c.low, c.high], ['b-a', c.high, c.urgHigh], ['b-ua', c.urgHigh, maxV]];
    bandas.forEach(function (b) { h += '<rect class="' + b[0] + '" x="' + L + '" width="' + (W - L - R) + '" y="' + Y(b[2]) + '" height="' + Math.max(0, Y(b[1]) - Y(b[2])) + '"/>'; });
    [c.urgLow, c.low, c.high, c.urgHigh].forEach(function (v) {
      h += '<line class="rejilla" x1="' + L + '" x2="' + (W - R) + '" y1="' + Y(v) + '" y2="' + Y(v) + '"/>';
      h += '<text class="eje" x="' + (L - 10) + '" y="' + (Y(v) + 7) + '" text-anchor="end">' + v + '</text>';
    });
    var paso = horas <= 3 ? 1800 : (horas <= 6 ? 3600 : 7200);
    for (var x = Math.ceil(t0 / paso) * paso; x <= t; x += paso) {
      h += '<line class="rejilla" x1="' + X(x) + '" x2="' + X(x) + '" y1="' + T + '" y2="' + (H - B) + '"/>';
      h += '<text class="eje" x="' + X(x) + '" y="' + (H - 12) + '" text-anchor="middle">' + horaTxt(new Date(x * 1000)) + '</text>';
    }
    if (pts.length === 0) {
      h += '<text class="vacio-txt" x="' + (W / 2) + '" y="' + (H / 2) + '">Sin lecturas en este período</text>';
    } else {
      var tramo = [], prev = null;
      var salida = function () { if (tramo.length > 1) h += '<polyline class="linea" points="' + tramo.join(' ') + '"/>'; tramo = []; };
      pts.forEach(function (p) {
        if (prev && p.t - prev.t > 25 * 60) salida();
        tramo.push(X(p.t).toFixed(1) + ',' + Y(p.v).toFixed(1));
        prev = p;
      });
      salida();
      var rad = horas <= 3 ? 6 : (horas <= 6 ? 4.5 : 3.5);
      pts.forEach(function (p, i) {
        var k = clasificar(p.v, c);
        h += '<circle cx="' + X(p.t).toFixed(1) + '" cy="' + Y(p.v).toFixed(1) + '" r="' + (i === pts.length - 1 ? rad * 1.8 : rad) + '" fill="var(--r-' + k + ')"/>';
      });
    }
    $('grafico').innerHTML = h;

    var st = $('stats');
    if (!pts.length) { st.innerHTML = ''; return; }
    var suma = 0, mn = Infinity, mx = -Infinity, en = 0, bajo = 0, alto = 0;
    pts.forEach(function (p) {
      suma += p.v; mn = Math.min(mn, p.v); mx = Math.max(mx, p.v);
      if (p.v < c.low) bajo++; else if (p.v > c.high) alto++; else en++;
    });
    var pc = function (n) { return Math.round((n / pts.length) * 100) + ' %'; };
    var tiles = [['Promedio', Math.round(suma / pts.length)], ['Mínimo', mn], ['Máximo', mx],
      ['En rango', pc(en)], ['Bajo ' + c.low, pc(bajo)], ['Sobre ' + c.high, pc(alto)]];
    st.innerHTML = tiles.map(function (x) { return '<div class="stat"><b>' + x[1] + '</b><span>' + esc(x[0]) + '</span></div>'; }).join('');
  }

  // ---------------------------------------------------------------------------
  // API para el código nativo
  // ---------------------------------------------------------------------------
  window.GV = {
    back: function () {
      var top = arriba();
      if (!top || cuerpo.classList.contains('compacto')) return false;
      if (top === 'dlgAviso' || top === 'dlgSinWeb') return false;
      if (top === 'dlgAsistente') return asistenteAtras();
      cerrar();
      return true;
    },
    openMenu: function () { abrirMenu(); },
    setCompact: function (b) {
      cuerpo.classList.toggle('compacto', !!b);
      if (b) cerrarTodo();
      render();
    },
    setPolling: function (b) {
      var antes = E.polling;
      E.polling = !!b;
      if (E.polling && !antes) { pedir(false); programarSondeo(); }
    },
    nativeEvent: function (n) {
      if (n === 'overlay-permiso') { cerrarTodo(); abrir('dlgPermiso', $('btnAbrirPermiso')); }
      else if (n === 'notif-denegada') toast('Sin permiso de notificaciones: actívalo en los ajustes del sistema para ver la glucosa en la barra.', 6000);
    }
  };

  // ---------------------------------------------------------------------------
  // Eventos
  // ---------------------------------------------------------------------------
  function enlazar() {
    $('btnMenu').addEventListener('click', function (e) { e.stopPropagation(); abrirMenu(); });
    $('vista').addEventListener('click', function () { if (!arriba()) abrirMenu(); });
    $('btnAceptar').addEventListener('click', function () {
      datos.guardarPrefLocal('avisoAceptado', VERSION).then(function () {
        cerrar();
        if (!cfg().configured) abrirAsistente(); else empezar();
      });
    });
    $('btnAvisoSalir').addEventListener('click', function () { datos.salir(); });
    $('asisFuente').addEventListener('click', function (e) {
      var b = e.target.closest('[data-fuente]');
      if (!b) return;
      var f = b.getAttribute('data-fuente');
      if (f === 'demo') guardarYEmpezar({ source: 'demo', demoScenario: 'rango', timezone: zonaHoraria() }, null);
      else asistenteDatos(f);
    });
    $('btnConectar').addEventListener('click', asistenteConectar);
    $('btnAsisAtras').addEventListener('click', asistenteAtras);
    $('menuItems').addEventListener('click', function (e) {
      var b = e.target.closest('[data-accion]');
      if (b) accionMenu(b.getAttribute('data-accion'));
    });
    $('escItems').addEventListener('click', function (e) {
      var b = e.target.closest('[data-esc]');
      if (!b) return;
      datos.guardarConfig({ demoScenario: b.getAttribute('data-esc') }).then(function (res) {
        if (res && res.ok) { E.config = res.config; E.lectura = null; E.consultado = false; }
        cerrarTodo();
        render();
        pedir(true);
      });
    });
    $('segFuente').addEventListener('click', function (e) {
      var b = e.target.closest('[data-fuente]');
      if (b) elegirFuenteAjustes(b.getAttribute('data-fuente'));
    });
    $('segHoras').addEventListener('click', function (e) {
      var b = e.target.closest('[data-horas]');
      if (b) { E.horas = +b.getAttribute('data-horas'); dibujarGrafico(); }
    });
    $('btnGuardar').addEventListener('click', guardarAjustes);
    $('btnAbrirPermiso').addEventListener('click', function () { datos.abrirPermisoVentana(); });
    $('btnPermSalir').addEventListener('click', function () { datos.salir(); });
    $('capa').addEventListener('click', function (e) {
      if (e.target.closest('[data-cerrar]')) cerrar();
    });

    // Modo puntero vs. control remoto (para mostrar el foco solo cuando sirve)
    document.addEventListener('pointerdown', function () { cuerpo.classList.add('puntero'); }, true);
    document.addEventListener('keydown', teclas, true);
    document.addEventListener('visibilitychange', function () {
      if (!document.hidden) { pedirBloqueo(); if (E.polling) pedir(false); }
    });
  }

  // Teclas del control remoto: e.key y, de respaldo, los keyCode del D-pad de Android
  // (19 arriba, 20 abajo, 21 izquierda, 22 derecha, 23 centro/OK).
  var DIR_KEY = { ArrowUp: 'arr', Up: 'arr', ArrowDown: 'aba', Down: 'aba', ArrowLeft: 'izq', Left: 'izq', ArrowRight: 'der', Right: 'der' };
  var DIR_CODE = { 19: 'arr', 20: 'aba', 21: 'izq', 22: 'der' };

  function teclas(e) {
    cuerpo.classList.remove('puntero');
    if (cuerpo.classList.contains('compacto')) return;
    var k = e.key, kc = e.keyCode || e.which, t = e.target || {};
    var tag = t.tagName || '';
    var tipo = (t.type || '').toLowerCase();
    var enTexto = tag === 'TEXTAREA' || (tag === 'INPUT' && ['button', 'checkbox', 'radio', 'range', 'submit'].indexOf(tipo) < 0);
    // Controles que usan izquierda/derecha para cambiar su valor o mover el cursor: no bloquearlos.
    var usaHorizontal = enTexto || tag === 'SELECT' || tipo === 'range';
    var dir = DIR_KEY[k] || DIR_CODE[kc];
    if (dir) {
      if (usaHorizontal && (dir === 'izq' || dir === 'der')) return;
      e.preventDefault();
      if (!arriba() && document.activeElement !== $('btnMenu')) { enfocar($('btnMenu')); return; }
      moverFoco(dir);
      return;
    }
    if (k === 'Tab' && arriba()) {          // el foco no sale del diálogo abierto
      var lista = enfocables($(arriba()));
      if (!lista.length) return;
      var i = lista.indexOf(document.activeElement);
      e.preventDefault();
      enfocar(lista[(i + (e.shiftKey ? -1 : 1) + lista.length) % lista.length]);
      return;
    }
    if (k === 'Enter' || k === 'Select' || kc === 23 || kc === 13) {
      if (!arriba() && cfg().configured && tag !== 'BUTTON') { e.preventDefault(); abrirMenu(); return; }
      // DPAD_CENTER sin traducir a Enter: activar el botón enfocado a mano.
      if (k !== 'Enter' && tag === 'BUTTON') { e.preventDefault(); t.click(); }
      return;
    }
    if (k === 'Escape' || k === 'GoBack' || k === 'BrowserBack' || (k === 'Backspace' && !enTexto && tag !== 'SELECT')) {
      if (window.GV.back()) e.preventDefault();
      return;
    }
    if (k === 'ContextMenu' || (k === 'm' && !enTexto)) { e.preventDefault(); abrirMenu(); }
  }

  // Pantalla siempre encendida en navegador (en Android lo hace la app).
  var bloqueo = null;
  function pedirBloqueo() {
    try {
      if (navigator.wakeLock && !bloqueo) {
        navigator.wakeLock.request('screen').then(function (l) {
          bloqueo = l;
          l.addEventListener('release', function () { bloqueo = null; });
        }, function () {});
      }
    } catch (e) { /* sin soporte */ }
  }

  // ---------------------------------------------------------------------------
  // Inicio
  // ---------------------------------------------------------------------------
  function empezar() {
    render();
    pedir(false);
    programarSondeo();
  }

  function iniciar() {
    enlazar();
    tickReloj();
    setInterval(tickReloj, 5000);
    setInterval(render, REDIBUJO_MS);
    pedirBloqueo();
    window.addEventListener('resize', render);
    render();
    datos.plataforma().then(function (p) {
      E.plat = p || {};
      if (E.plat.inPip) cuerpo.classList.add('compacto');
      if (!datos.disponible) {
        E.consultado = true;
        E.error = 'Versión web próximamente.';
        render();
        abrir('dlgSinWeb');
        return null;
      }
      return datos.leerConfig().then(function (c) {
        E.config = c || {};
        aplicarNoche();
        return datos.prefLocal('avisoAceptado');
      }).then(function (aceptado) {
        render();
        if (!aceptado) abrirAviso();
        else if (!cfg().configured) abrirAsistente();
        else empezar();
      });
    });
  }

  iniciar();
})();
