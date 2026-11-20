/*
 * GlucoVista 2.1 — lógica de la interfaz (ES5: funciona en el WebView de Android 5.0, Chromium 37).
 * Todo acceso a datos/configuración pasa por `datos` (datos.js).
 * Expone window.GV para el código nativo: back(), openMenu(), setCompact(b), setPolling(b), nativeEvent(n).
 * Temporizadores: datos 1 vez por minuto, reloj 1 vez por minuto (alineado al cambio de minuto)
 * y uno puntual para el momento exacto en que la lectura pasa a «vieja». Nada corre en bucle.
 */
(function () {
  'use strict';

  var VERSION = '2.1.0';
  var SONDEO_MS = 60000;
  var QUEMADO_CADA_MIN = 3;
  var DESPLAZAMIENTOS = [[0, 0], [5, 3], [-4, 5], [6, -3], [-5, -4], [3, -6], [-6, 2]];

  var cuerpo = document.body;
  function $(id) { return document.getElementById(id); }

  var E = {
    plat: {},
    config: {},
    lectura: null,
    error: null,
    consultado: false,
    polling: true,
    pidiendo: false,
    pila: [],
    focoPrevio: [],
    horas: 3,
    asisFuente: null,
    ajFuente: null,
    ajNoche: 'auto',
    sondeo: null,
    temporizadorViejo: null,
    compactoNativo: false,
    puntero: false,
    tema: 'viejo',
    estado: 'cargando',
    minutos: 0,
    paso: 1
  };

  var NOMBRES_RANGO = { ub: 'URGENTE BAJA', b: 'BAJA', ok: 'EN RANGO', a: 'ALTA', ua: 'URGENTE ALTA' };
  var FUENTES = { llu: 'LibreLinkUp', ns: 'Nightscout', demo: 'DEMO' };
  var ESCENARIOS = [
    ['rango', 'En rango', 'ok'], ['baja', 'Baja', 'b'], ['urgbaja', 'Urgente baja', 'ub'],
    ['alta', 'Alta', 'a'], ['urgalta', 'Urgente alta', 'ua'], ['sindatos', 'Sin datos recientes', ''],
    ['ciclo', 'Ciclo (cambia cada minuto)', '']
  ];
  var REGIONES = [
    ['auto', 'Automática / Global'], ['la', 'Latinoamérica'], ['us', 'EE.UU.'], ['ca', 'Canadá'],
    ['eu', 'Europa'], ['eu2', 'Europa 2'], ['de', 'Alemania'], ['fr', 'Francia'],
    ['ap', 'Asia-Pacífico'], ['au', 'Australia'], ['ae', 'Emiratos Árabes'], ['jp', 'Japón']
  ];

  // ---------------------------------------------------------------------------
  // Utilidades (sin APIs posteriores a Chrome 37)
  // ---------------------------------------------------------------------------
  function ahora() { return new Date().getTime() / 1000; }
  function esc(s) {
    return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
    });
  }
  function dos(n) { return (n < 10 ? '0' : '') + n; }
  function horaTxt(d) { return dos(d.getHours()) + ':' + dos(d.getMinutes()); }
  function num(v, d) { var n = parseInt(v, 10); return isNaN(n) ? d : n; }
  function cfg() { return E.config || {}; }
  function on(el, ev, fn) { el.addEventListener(ev, fn, false); }
  function texto(id, t) { $(id).textContent = t; }

  /** Equivalente a Element.closest(), que llegó en Chrome 41. */
  function ancestro(el, attr) {
    while (el && el !== document) {
      if (el.getAttribute && el.getAttribute(attr) != null) return el;
      el = el.parentNode;
    }
    return null;
  }

  function clase(el, nombre, poner) {
    var lista = (' ' + el.className + ' ').replace(' ' + nombre + ' ', ' ');
    el.className = (poner ? lista + nombre : lista).replace(/^\s+|\s+$/g, '').replace(/\s+/g, ' ');
  }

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
    function una(dy) {
      return '<g transform="translate(0,' + dy + ')"><line x1="-40" y1="0" x2="10" y2="0" stroke="currentColor" stroke-width="15" stroke-linecap="round"/>' +
        '<polygon points="46,0 4,-27 4,27" fill="currentColor" stroke="currentColor" stroke-width="5" stroke-linejoin="round"/></g>';
    }
    var grados = { '-3': 90, '-2': 90, '-1': 45, '0': 0, '1': -45, '2': -90, '3': -90 }[String(t)];
    var dentro = (t === 3 || t === -3) ? una(-21) + una(21) : una(0);
    return '<svg viewBox="-50 -50 100 100" aria-hidden="true"><g transform="rotate(' + grados + ')">' + dentro + '</g></svg>';
  }

  function toast(txt, ms) {
    var t = $('toast');
    t.textContent = txt;
    t.hidden = false;
    clearTimeout(toast.t);
    toast.t = setTimeout(function () { t.hidden = true; }, ms || 3500);
  }

  function zonaHoraria() {
    try { return Intl.DateTimeFormat().resolvedOptions().timeZone || ''; } catch (e) { return ''; }
  }

  // ---------------------------------------------------------------------------
  // Tema (color dinámico Material You por clase estática)
  // ---------------------------------------------------------------------------
  function aplicarClasesCuerpo() {
    var c = 't-' + E.tema;
    if (E.compactoNativo || esPantallaMini()) c += ' compacto';
    if (E.puntero) c += ' puntero';
    if (cuerpo.className !== c) cuerpo.className = c;
  }
  function esPantallaMini() { return window.innerHeight <= 260 && window.innerWidth <= 640; }

  /** Tamaño base de letra según la pantalla (sustituye a clamp(), que no existe en Chrome 37). */
  function ajustarEscala() {
    var w = window.innerWidth, h = window.innerHeight;
    var f = (1.05 * w + 1.15 * h) / 100;
    if (h > w) f = (0.9 * w + 1.0 * h) / 100;
    f = Math.max(15, Math.min(28, f));
    document.documentElement.style.fontSize = f.toFixed(1) + 'px';
  }

  /** El número llena la tarjeta héroe lo más posible, sin que la flecha lo toque. */
  function ajustarValor() {
    var hero = $('hero'), lec = $('lectura');
    if (!hero.offsetWidth) return;
    var cs = window.getComputedStyle(hero);
    var anchoDisp = hero.clientWidth - parseFloat(cs.paddingLeft) - parseFloat(cs.paddingRight);
    var altoDisp = hero.clientHeight - parseFloat(cs.paddingTop) - parseFloat(cs.paddingBottom);
    var extras = ['sub', 'avisoViejo', 'edadCompacta'];
    for (var i = 0; i < extras.length; i++) {
      var el = $(extras[i]);
      if (el.offsetHeight) {
        var m = window.getComputedStyle(el);
        altoDisp -= el.offsetHeight + parseFloat(m.marginTop);
      }
    }
    lec.style.fontSize = '100px';
    var ancho100 = lec.scrollWidth;
    if (!ancho100) return;
    var porAncho = 100 * anchoDisp * 0.97 / ancho100;
    var porAlto = altoDisp / 0.92;
    var tam = Math.max(24, Math.min(porAncho, porAlto, window.innerHeight * 0.62));
    lec.style.fontSize = Math.floor(tam) + 'px';
  }

  // ---------------------------------------------------------------------------
  // Pantalla principal
  // ---------------------------------------------------------------------------
  var PESOS = [12, 12, 38, 19, 19];
  /** Escala por tramos: cada rango ocupa una parte fija del indicador (0..1). */
  function escala(c) {
    var lim = [40, c.urgLow, c.low, c.high, c.urgHigh, 350];
    return function (v) {
      v = Math.max(40, Math.min(350, v));
      var base = 0;
      for (var i = 0; i < 5; i++) {
        if (v <= lim[i + 1] || i === 4) {
          var f = (v - lim[i]) / Math.max(1, lim[i + 1] - lim[i]);
          return (base + Math.max(0, Math.min(1, f)) * PESOS[i]) / 100;
        }
        base += PESOS[i];
      }
      return 1;
    };
  }

  function punto(f, r) {
    var a = Math.PI * (1 - f);
    return [100 + r * Math.cos(a), 100 - r * Math.sin(a)];
  }

  /** Indicador de rango M3: arco segmentado con marcador. */
  function pintarIndicador(c, valor) {
    var s = escala(c), R = 78, claves = ['ub', 'b', 'ok', 'a', 'ua'];
    var h = '<svg viewBox="0 0 200 116" aria-hidden="true">';
    var ini = 0;
    for (var i = 0; i < 5; i++) {
      var fin = ini + PESOS[i] / 100;
      var p1 = punto(ini + (i ? 0.012 : 0), R), p2 = punto(fin - (i < 4 ? 0.012 : 0), R);
      h += '<path class="r-' + claves[i] + '" d="M' + p1[0].toFixed(1) + ' ' + p1[1].toFixed(1) + ' A' + R + ' ' + R +
        ' 0 0 1 ' + p2[0].toFixed(1) + ' ' + p2[1].toFixed(1) + '" fill="none" stroke-width="16" stroke-linecap="butt"/>';
      ini = fin;
    }
    var umbrales = [c.urgLow, c.low, c.high, c.urgHigh];
    for (var j = 0; j < umbrales.length; j++) {
      var q = punto(s(umbrales[j]), 54);
      h += '<text class="gauge-et" x="' + q[0].toFixed(1) + '" y="' + (q[1] + 5).toFixed(1) + '" text-anchor="middle">' + umbrales[j] + '</text>';
    }
    if (valor != null) {
      var m = punto(s(valor), R);
      h += '<circle class="gauge-marca" cx="' + m[0].toFixed(1) + '" cy="' + m[1].toFixed(1) + '" r="9" stroke-width="4"/>';
    }
    $('gauge').innerHTML = h + '</svg>';
  }

  function pintarSpark(r, c, t) {
    var pts = [];
    var hist = r && r.history ? r.history : [];
    for (var i = 0; i < hist.length; i++) if (hist[i].t >= t - 3 * 3600 && hist[i].t <= t + 600) pts.push(hist[i]);
    if (pts.length < 2) { $('spark').innerHTML = ''; return; }
    var t0 = t - 3 * 3600, maxV = 300;
    for (i = 0; i < pts.length; i++) if (pts[i].v + 20 > maxV) maxV = Math.min(450, pts[i].v + 20);
    function X(tt) { return ((tt - t0) / (3 * 3600)) * 300; }
    function Y(v) { return 96 - ((Math.max(40, Math.min(maxV, v)) - 40) / (maxV - 40)) * 92; }
    var h = '<svg viewBox="0 0 300 100" preserveAspectRatio="none" aria-hidden="true">' +
      '<rect class="spark-banda" x="0" width="300" y="' + Y(c.high).toFixed(1) + '" height="' + (Y(c.low) - Y(c.high)).toFixed(1) + '" rx="4"/>';
    var tramo = [], prev = null;
    function salida() {
      if (tramo.length > 1) h += '<polyline class="spark-curva" vector-effect="non-scaling-stroke" points="' + tramo.join(' ') + '"/>';
      tramo = [];
    }
    for (i = 0; i < pts.length; i++) {
      if (prev && pts[i].t - prev.t > 25 * 60) salida();
      tramo.push(X(pts[i].t).toFixed(1) + ',' + Y(pts[i].v).toFixed(1));
      prev = pts[i];
    }
    salida();
    $('spark').innerHTML = h + '</svg>';
  }

  function render() {
    var c = cfg(), r = E.lectura, t = ahora();
    var estado;
    if (!r || r.mgdl == null) estado = E.consultado ? 'vacio' : 'cargando';
    else if (!vigente(r, c, t)) estado = 'viejo';
    else estado = clasificar(r.mgdl, c);
    var normal = NOMBRES_RANGO[estado] != null;
    E.estado = estado;
    // Sin configurar (primer uso): tema verde de la marca. Dato viejo / sin datos: neutro gris.
    E.tema = normal ? estado : (c.configured ? 'viejo' : 'ok');
    cuerpo.setAttribute('data-estado', estado);
    aplicarClasesCuerpo();
    var m = edadMin(r, t);
    var compacto = cuerpo.className.indexOf('compacto') >= 0;

    texto('valor', r && r.mgdl != null ? r.mgdl : '---');
    $('flecha').innerHTML = normal ? svgFlecha(r.trend) : '';
    texto('tendTxt', normal && r.trend != null && r.trendText ? ' · ' + r.trendText : '');
    texto('rango', normal ? NOMBRES_RANGO[estado] : (estado === 'cargando' ? 'Cargando…' : ''));
    texto('edad', normal ? textoEdad(m) : '');
    texto('edadCompacta', normal ? textoEdad(m) : '');

    var aviso = '', titulo = 'Sin datos recientes';
    if (estado === 'viejo' && compacto) aviso = 'Sin datos · ' + (m == null ? 'hora desconocida' : textoEdad(m));
    else if (estado === 'viejo') aviso = (m == null ? 'no se pudo leer la hora de la última lectura' : 'última lectura ' + textoEdad(m)) + ' · ' + r.mgdl + ' mg/dL';
    else if (estado === 'vacio') { titulo = 'Sin datos'; aviso = E.error || 'Esperando la primera lectura…'; }
    texto('avisoViejoTit', titulo);
    texto('avisoViejoTxt', aviso);

    texto('paciente', c.patientName || (r && r.patient) || 'GlucoVista');
    var src = (r && r.source) || c.source || '';
    var chip = $('fuente');
    chip.textContent = src === 'demo' ? 'DEMO · datos simulados' : (FUENTES[src] || '');
    chip.className = 'chip chip-outline' + (src === 'demo' ? ' chip-demo' : '');

    var prob = $('problema');
    if (E.error && r && r.mgdl != null) {
      texto('problemaTxt', E.error);
      prob.hidden = false;
    } else prob.hidden = true;

    if (c.urgLow != null) pintarIndicador(c, normal ? r.mgdl : null);
    pintarSpark(r, c, t);
    document.title = normal ? r.mgdl + ' ' + (r.arrow || '') + ' · GlucoVista' : 'GlucoVista';
    ajustarValor();
    programarCambioAViejo();
  }

  /** Un solo temporizador para redibujar justo cuando la lectura deja de ser vigente. */
  function programarCambioAViejo() {
    clearTimeout(E.temporizadorViejo);
    var r = E.lectura;
    if (!r || r.time == null || NOMBRES_RANGO[E.estado] == null) return;
    var ms = (r.time + num(cfg().staleMin, 5) * 60 + 1 - ahora()) * 1000;
    if (ms > 0 && ms < 3600000) E.temporizadorViejo = setTimeout(render, ms);
  }

  // Reloj, «hace X min», brillo nocturno y protección contra quemado: una vez por minuto.
  function cadaMinuto() {
    texto('reloj', horaTxt(new Date()));
    aplicarNoche();
    E.minutos++;
    if (E.minutos % QUEMADO_CADA_MIN === 0) moverContraQuemado();
    if (E.lectura) render();
    var d = new Date();
    setTimeout(cadaMinuto, (60 - d.getSeconds()) * 1000 - d.getMilliseconds() + 30);
  }

  function moverContraQuemado() {
    var v = $('vista');
    var p = cfg().burnIn === false ? [0, 0] : DESPLAZAMIENTOS[(E.paso++) % DESPLAZAMIENTOS.length];
    var tr = p[0] || p[1] ? 'translate(' + p[0] + 'px,' + p[1] + 'px)' : '';
    v.style.webkitTransform = tr;
    v.style.transform = tr;
  }

  function aplicarNoche() {
    var c = cfg(), activo = false;
    if (c.nightMode === 'on') activo = true;
    else if (c.nightMode === 'auto') {
      var d = new Date(), mins = d.getHours() * 60 + d.getMinutes();
      var a = minDe(c.nightFrom, 22 * 60), b = minDe(c.nightTo, 7 * 60);
      activo = a <= b ? (mins >= a && mins < b) : (mins >= a || mins < b);
    }
    $('atenuar').style.opacity = activo ? Math.min(0.9, num(c.nightLevel, 60) / 100) : 0;
  }
  function minDe(s, d) {
    var m = /^(\d{1,2}):(\d{2})$/.exec(s || '');
    return m ? parseInt(m[1], 10) * 60 + parseInt(m[2], 10) : d;
  }

  // ---------------------------------------------------------------------------
  // Datos
  // ---------------------------------------------------------------------------
  function pedir(forzar) {
    if (E.pidiendo || !cfg().configured) return;
    E.pidiendo = true;
    datos.obtenerLectura(!!forzar, function (r) {
      E.pidiendo = false;
      E.consultado = true;
      if (!r) r = { ok: false, error: 'Sin respuesta.' };
      if (r.mgdl != null) {
        // Regla 3: si falla, el nativo devuelve la última válida; igual se guarda aquí.
        if (!E.lectura || r.ok || r.time == null || E.lectura.time == null || r.time >= E.lectura.time || r.source !== E.lectura.source) E.lectura = r;
      }
      E.error = r.ok ? null : (r.error || 'No se pudo leer la glucosa.');
      render();
    });
  }

  function programarSondeo() {
    clearInterval(E.sondeo);
    E.sondeo = setInterval(function () { if (E.polling) pedir(false); }, SONDEO_MS);
  }

  // ---------------------------------------------------------------------------
  // Diálogos y foco
  // ---------------------------------------------------------------------------
  function enfocables(cont) {
    var l = cont.querySelectorAll('button, input, select');
    var out = [];
    for (var i = 0; i < l.length; i++) {
      if (l[i].disabled || l[i].offsetParent === null) continue;
      out.push(l[i]);
    }
    return out;
  }

  function enfocar(e) {
    if (!e) return;
    e.focus();
    if (e.scrollIntoViewIfNeeded) e.scrollIntoViewIfNeeded(false);
  }

  function abrir(id, primero) {
    $('capa').hidden = false;
    if (E.pila.length) $(E.pila[E.pila.length - 1]).hidden = true;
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
      var top = $(E.pila[E.pila.length - 1]);
      top.hidden = false;
      enfocar(prev && document.body.contains(prev) && prev.offsetParent ? prev : enfocables(top)[0]);
    } else {
      $('capa').hidden = true;
      enfocar($('btnMenu'));
    }
  }

  function cerrarTodo() { while (E.pila.length) cerrar(); }
  function arriba() { return E.pila.length ? E.pila[E.pila.length - 1] : null; }

  /** Navegación espacial con flechas: el elemento más cercano en esa dirección, dentro del diálogo abierto. */
  function moverFoco(dir) {
    var cont = arriba() ? $(arriba()) : $('vista');
    var lista = enfocables(cont);
    if (!lista.length) return;
    var act = document.activeElement;
    if (lista.indexOf(act) < 0) { enfocar(lista[0]); return; }
    var a = act.getBoundingClientRect();
    var ax = a.left + a.width / 2, ay = a.top + a.height / 2;
    var mejor = null, mejorP = Infinity;
    for (var i = 0; i < lista.length; i++) {
      var e = lista[i];
      if (e === act) continue;
      var b = e.getBoundingClientRect();
      var bx = b.left + b.width / 2, by = b.top + b.height / 2, prim, sec;
      if (dir === 'der') { if (bx <= ax + 4) continue; prim = Math.max(0, b.left - a.right); sec = Math.abs(by - ay); }
      else if (dir === 'izq') { if (bx >= ax - 4) continue; prim = Math.max(0, a.left - b.right); sec = Math.abs(by - ay); }
      else if (dir === 'aba') { if (by <= ay + 4) continue; prim = Math.max(0, b.top - a.bottom); sec = Math.abs(bx - ax); }
      else { if (by >= ay - 4) continue; prim = Math.max(0, a.top - b.bottom); sec = Math.abs(bx - ax); }
      var p = prim + sec * 2.2;
      if (p < mejorP) { mejorP = p; mejor = e; }
    }
    if (mejor) enfocar(mejor);
  }

  // ---------------------------------------------------------------------------
  // Componentes M3: interruptores, deslizadores, segmentados
  // ---------------------------------------------------------------------------
  function ponerSwitch(boton, valor) {
    boton.setAttribute('aria-checked', valor ? 'true' : 'false');
    var sw = boton.querySelector('.sw');
    if (sw) clase(sw, 'on', valor);
  }
  function leerSwitch(boton) { return boton.getAttribute('aria-checked') === 'true'; }

  function actualizarDeslizador(inp) {
    var min = parseFloat(inp.min), max = parseFloat(inp.max), v = parseFloat(inp.value);
    inp.style.backgroundSize = (((v - min) / (max - min)) * 100).toFixed(1) + '% 100%';
    var et = $('v' + inp.id.substring(2));
    if (et) et.textContent = v + (inp.getAttribute('data-sufijo') || '');
  }
  function ponerDeslizador(id, valor) {
    var inp = $(id);
    if (valor < parseFloat(inp.min)) inp.min = valor;
    if (valor > parseFloat(inp.max)) inp.max = valor;
    inp.value = valor;
    actualizarDeslizador(inp);
  }

  function marcarSegmento(cont, attr, valor) {
    var segs = cont.querySelectorAll('.seg');
    for (var i = 0; i < segs.length; i++) clase(segs[i], 'on', segs[i].getAttribute(attr) === String(valor));
  }

  // ---------------------------------------------------------------------------
  // Formularios de fuente (asistente y Ajustes): campos de texto M3 outlined
  // ---------------------------------------------------------------------------
  function opciones(lista, actual) {
    var h = '';
    for (var i = 0; i < lista.length; i++) {
      h += '<option value="' + esc(lista[i][0]) + '"' + (lista[i][0] === actual ? ' selected' : '') + '>' + esc(lista[i][1]) + '</option>';
    }
    return h;
  }
  function campo(etiqueta, control) {
    return '<label class="campo"><span class="campo-et">' + etiqueta + '</span>' + control + '</label>';
  }

  function camposFuente(fuente, cont, c, conNombre) {
    var h = '';
    if (fuente === 'llu') {
      h += campo('Correo de la cuenta seguidora', '<input data-k="lluEmail" type="email" autocomplete="username" spellcheck="false" value="' + esc(c.lluEmail || '') + '" placeholder="seguidor@correo.cl">');
      h += campo('Contraseña', '<input data-k="lluPassword" type="password" autocomplete="current-password" value="" placeholder="' +
        (c.hasLluPassword ? '•••••••• guardada (déjala vacía para no cambiarla)' : 'Contraseña de LibreLinkUp') + '">');
      h += campo('Región', '<select data-k="lluRegion">' + opciones(REGIONES, c.lluRegion || 'auto') + '</select>');
      h += '<p class="ayuda tenue">Usa una cuenta de <b>seguidor</b> de LibreLinkUp (la que recibe la invitación del paciente), no la cuenta principal del paciente.</p>';
    } else if (fuente === 'ns') {
      h += campo('Dirección de Nightscout', '<input data-k="nsUrl" type="url" spellcheck="false" autocomplete="off" value="' + esc(c.nsUrl || '') + '" placeholder="https://mi-nightscout.ejemplo.cl">');
      h += campo('Token de lectura (opcional)', '<input data-k="nsToken" type="text" spellcheck="false" autocomplete="off" value="" placeholder="' +
        (c.hasNsToken ? '•••••••• guardado (déjalo vacío para no cambiarlo)' : 'lector-abc123…') + '">');
      h += '<p class="ayuda tenue">Con o sin https:// y con o sin «/» al final.</p>';
    } else if (fuente === 'demo') {
      h += campo('Escenario', '<select data-k="demoScenario">' + opciones(ESCENARIOS, c.demoScenario || 'rango') + '</select>');
      h += '<p class="ayuda tenue">Datos simulados. La pantalla muestra «DEMO» todo el tiempo.</p>';
    }
    if (conNombre) {
      h += campo('Nombre a mostrar (opcional)', '<input data-k="patientName" type="text" maxlength="30" autocomplete="off" value="' + esc(c.patientName || '') + '" placeholder="Por ejemplo: Abuela Rosa">');
    }
    cont.innerHTML = h;
  }

  function leerCampos(cont) {
    var o = {}, l = cont.querySelectorAll('[data-k]');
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
    clase($('paso2'), 'on', false);
    clase($('paso3'), 'on', false);
    abrir('dlgAsistente');
  }

  function asistenteDatos(fuente) {
    E.asisFuente = fuente;
    $('asisFuente').hidden = true;
    $('asisDatos').hidden = false;
    clase($('paso2'), 'on', true);
    texto('tAsisDatos', 'Conectar ' + FUENTES[fuente]);
    $('asisResultado').hidden = true;
    camposFuente(fuente, $('asisCampos'), cfg(), true);
    $('btnConectar').disabled = false;
    texto('btnConectar', 'Probar y conectar');
    enfocar(enfocables($('asisCampos'))[0]);
  }

  function asistenteAtras() {
    if (!$('asisDatos').hidden) {
      $('asisDatos').hidden = true;
      $('asisFuente').hidden = false;
      clase($('paso2'), 'on', false);
      enfocar(document.querySelector('#asisFuente [data-fuente="' + (E.asisFuente || 'llu') + '"]'));
      return true;
    }
    return false;
  }

  function guardarYEmpezar(cambios, el) {
    var res = datos.guardarConfig(cambios);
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
    texto('btnConectar', 'Probando…');
    mostrarResultado(el, 'info', 'Conectando con ' + esc(FUENTES[E.asisFuente]) + '…');
    datos.probarConfig(cambios, function (r) {
      if (!r || !r.ok) {
        btn.disabled = false;
        texto('btnConectar', 'Probar y conectar');
        mostrarResultado(el, 'error', esc((r && r.error) || 'No se pudo conectar.'));
        enfocar(btn);
        return;
      }
      clase($('paso3'), 'on', true);
      mostrarResultado(el, 'ok', '✓ Conectado' + (r.patient ? ' a <b>' + esc(r.patient) + '</b>' : '') +
        (r.mgdl != null ? '. Última lectura: <b>' + r.mgdl + ' mg/dL</b> (' + textoEdad(edadMin(r, ahora())) + ').' : '.'));
      texto('btnConectar', 'Guardando…');
      setTimeout(function () {
        if (!guardarYEmpezar(cambios, el)) { btn.disabled = false; texto('btnConectar', 'Probar y conectar'); }
      }, 1200);
    });
  }

  // ---------------------------------------------------------------------------
  // Menú
  // ---------------------------------------------------------------------------
  function textoMiniatura(p) {
    if (p.miniMode === 'overlay-permiso') return 'Ventana flotante: falta el permiso «Mostrar sobre otras apps»';
    if (p.miniReason) return p.miniReason;
    return p.miniMode === 'pip' ? 'Picture-in-Picture del sistema' : 'Ventana flotante';
  }

  function abrirMenu() {
    if (!cfg().configured || cuerpo.className.indexOf('compacto') >= 0) return;
    if (arriba() === 'dlgMenu') return;
    cerrarTodo();
    E.plat = datos.plataforma() || {};
    var android = E.plat.platform === 'android';
    $('itemMini').hidden = !android;
    texto('miniSub', textoMiniatura(E.plat));
    $('itemNotif').hidden = !E.plat.notifSupported;
    ponerSwitch($('itemNotif'), !!E.plat.notifEnabled);
    texto('notifSub', E.plat.notifEnabled ? 'Notificación fija activada' : 'Notificación fija con el valor');
    $('itemEscenario').hidden = cfg().source !== 'demo';
    var esc0 = null;
    for (var i = 0; i < ESCENARIOS.length; i++) if (ESCENARIOS[i][0] === cfg().demoScenario) esc0 = ESCENARIOS[i];
    texto('escSub', esc0 ? esc0[1] : '');
    $('itemSalir').hidden = !E.plat.canExit;
    var r = E.lectura;
    texto('actSub', r && r.fetchedAt ? 'Última consulta: ' + horaTxt(new Date(r.fetchedAt * 1000)) : 'Pedir una lectura nueva');
    abrir('dlgMenu');
  }

  function accionMenu(a) {
    if (a === 'grafico') { abrir('dlgGrafico', document.querySelector('#segHoras [data-horas="' + E.horas + '"]')); dibujarGrafico(); }
    else if (a === 'ajustes') abrirAjustes();
    else if (a === 'mini') { cerrarTodo(); datos.modoMiniatura(); }
    else if (a === 'notif') {
      var nuevo = !E.plat.notifEnabled;
      datos.notificacion(nuevo);
      E.plat.notifEnabled = nuevo;
      ponerSwitch($('itemNotif'), nuevo);
      texto('notifSub', nuevo ? 'Notificación fija activada' : 'Notificación fija con el valor');
      toast(nuevo ? 'Glucosa en la barra: activada' : 'Glucosa en la barra: desactivada');
    }
    else if (a === 'escenario') abrirEscenarios();
    else if (a === 'actualizar') { cerrarTodo(); toast('Actualizando…', 1500); pedir(true); }
    else if (a === 'acerca') { texto('version', 'v' + VERSION); abrir('dlgAcerca'); }
    else if (a === 'salir') datos.salir();
  }

  function abrirEscenarios() {
    var h = '', activo = null;
    for (var i = 0; i < ESCENARIOS.length; i++) {
      var e = ESCENARIOS[i], sel = e[0] === cfg().demoScenario;
      h += '<button class="item" type="button" data-esc="' + e[0] + '">' +
        '<i class="pt ' + (e[2] ? 'fondo-' + e[2] : '') + '" style="' + (e[2] ? '' : 'background-color:#8C95A8') + '"></i>' +
        '<span class="item-txt"><span class="item-tit">' + esc(e[1]) + '</span></span>' +
        (sel ? '<svg class="item-check"><use xlink:href="#i-check"/></svg>' : '') + '</button>';
    }
    $('escItems').innerHTML = h;
    activo = document.querySelector('#escItems [data-esc="' + cfg().demoScenario + '"]');
    abrir('dlgEscenario', activo);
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
    marcarSegmento($('segFuente'), 'data-fuente', f);
    camposFuente(f, $('ajCampos'), cfg(), false);
  }

  function elegirNoche(modo) {
    E.ajNoche = modo;
    marcarSegmento($('segNoche'), 'data-noche', modo);
    $('ajHorario').hidden = modo !== 'auto';
  }

  function refrescarNocheVisible() { $('ajNocheOpc').hidden = !leerSwitch($('ajNocheSw')); }

  function textoArranque() {
    var p = E.plat;
    if (p.sdk >= 29 && !p.overlayPermission) return 'En Android 10 o superior necesita el permiso «Mostrar sobre otras apps» (ver Modo miniatura). Sin él no se abrirá sola.';
    return 'Se abre sola al terminar de encender el equipo';
  }

  function abrirAjustes() {
    var c = cfg();
    E.plat = datos.plataforma() || {};
    elegirFuenteAjustes(c.source || 'llu');
    $('ajNombre').value = c.patientName || '';
    ponerDeslizador('ajViejo', num(c.staleMin, 5));
    ponerDeslizador('ajUB', num(c.urgLow, 55));
    ponerDeslizador('ajB', num(c.low, 70));
    ponerDeslizador('ajA', num(c.high, 180));
    ponerDeslizador('ajUA', num(c.urgHigh, 250));
    ponerDeslizador('ajNivel', num(c.nightLevel, 60));
    ponerSwitch($('ajBurn'), c.burnIn !== false);
    ponerSwitch($('ajBoot'), !!c.openOnBoot);
    $('ajBoot').hidden = E.plat.platform !== 'android';
    texto('ajBootSub', textoArranque());
    ponerSwitch($('ajNocheSw'), c.nightMode === 'on' || c.nightMode === 'auto');
    elegirNoche(c.nightMode === 'on' ? 'on' : 'auto');
    refrescarNocheVisible();
    llenarHoras($('ajDesde'), c.nightFrom || '22:00');
    llenarHoras($('ajHasta'), c.nightTo || '07:00');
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
    cambios.nightMode = leerSwitch($('ajNocheSw')) ? E.ajNoche : 'off';
    cambios.nightFrom = $('ajDesde').value;
    cambios.nightTo = $('ajHasta').value;
    cambios.nightLevel = num($('ajNivel').value, 60);
    cambios.burnIn = leerSwitch($('ajBurn'));
    cambios.openOnBoot = leerSwitch($('ajBoot'));
    cambios.timezone = zonaHoraria();
    if (!(cambios.urgLow < cambios.low && cambios.low < cambios.high && cambios.high < cambios.urgHigh)) {
      mostrarResultado(el, 'error', 'Los rangos deben cumplir: urgente baja &lt; baja &lt; alta &lt; urgente alta.');
      enfocar(btn);
      return;
    }
    // ¿Cambió la conexión? Entonces se valida antes de guardar.
    var f = cambios.source, probar = f !== c.source;
    if (f === 'llu') probar = probar || cambios.lluEmail !== c.lluEmail || cambios.lluRegion !== c.lluRegion || !!cambios.lluPassword;
    if (f === 'ns') probar = probar || cambios.nsUrl !== c.nsUrl || !!cambios.nsToken;
    if (f === 'demo') probar = false;
    btn.disabled = true;
    function seguir() {
      var res = datos.guardarConfig(cambios);
      btn.disabled = false;
      if (!res || !res.ok) { mostrarResultado(el, 'error', esc((res && res.error) || 'No se pudo guardar.')); enfocar(btn); return; }
      var cambioFuente = res.config.source !== c.source || probar || res.config.demoScenario !== c.demoScenario;
      E.config = res.config;
      if (cambioFuente) { E.lectura = null; E.error = null; E.consultado = false; }
      cerrarTodo();
      render();
      aplicarNoche();
      if (E.config.burnIn === false) moverContraQuemado();
      toast('Ajustes guardados');
      pedir(cambioFuente);
    }
    if (!probar) { seguir(); return; }
    mostrarResultado(el, 'info', 'Probando la conexión con ' + esc(FUENTES[f]) + '…');
    datos.probarConfig(cambios, function (r) {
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
    marcarSegmento($('segHoras'), 'data-horas', horas);
    var caja = $('grafico');
    var H = 420, L = 64, R = 16, T = 14, B = 44;
    var W = caja.clientWidth > 0 && caja.clientHeight > 0 ? Math.max(500, Math.round(H * caja.clientWidth / caja.clientHeight)) : 1000;
    var t0 = t - horas * 3600;
    var pts = [], hist = r && r.history ? r.history : [], i;
    for (i = 0; i < hist.length; i++) if (hist[i].t >= t0 && hist[i].t <= t + 600) pts.push(hist[i]);
    var maxV = 300;
    for (i = 0; i < pts.length; i++) if (pts[i].v + 20 > maxV) maxV = Math.min(450, pts[i].v + 20);
    function X(tt) { return L + ((tt - t0) / (horas * 3600)) * (W - L - R); }
    function Y(v) { return T + (1 - (Math.max(40, Math.min(maxV, v)) - 40) / (maxV - 40)) * (H - T - B); }
    var h = '<svg viewBox="0 0 ' + W + ' ' + H + '" role="img" aria-label="Gráfico de glucosa">';
    var bandas = [['ub', 40, c.urgLow], ['b', c.urgLow, c.low], ['ok', c.low, c.high], ['a', c.high, c.urgHigh], ['ua', c.urgHigh, maxV]];
    for (i = 0; i < bandas.length; i++) {
      h += '<rect class="r-' + bandas[i][0] + '" fill-opacity="0.13" stroke="none" x="' + L + '" width="' + (W - L - R) + '" y="' + Y(bandas[i][2]).toFixed(1) +
        '" height="' + Math.max(0, Y(bandas[i][1]) - Y(bandas[i][2])).toFixed(1) + '"/>';
    }
    var lims = [c.urgLow, c.low, c.high, c.urgHigh];
    for (i = 0; i < lims.length; i++) {
      h += '<line class="graf-rejilla" x1="' + L + '" x2="' + (W - R) + '" y1="' + Y(lims[i]).toFixed(1) + '" y2="' + Y(lims[i]).toFixed(1) + '"/>';
      h += '<text class="graf-eje" x="' + (L - 10) + '" y="' + (Y(lims[i]) + 7).toFixed(1) + '" text-anchor="end">' + lims[i] + '</text>';
    }
    var paso = horas <= 3 ? 1800 : (horas <= 6 ? 3600 : 7200);
    for (var x = Math.ceil(t0 / paso) * paso; x <= t; x += paso) {
      h += '<line class="graf-rejilla" x1="' + X(x).toFixed(1) + '" x2="' + X(x).toFixed(1) + '" y1="' + T + '" y2="' + (H - B) + '"/>';
      h += '<text class="graf-eje" x="' + X(x).toFixed(1) + '" y="' + (H - 12) + '" text-anchor="middle">' + horaTxt(new Date(x * 1000)) + '</text>';
    }
    if (!pts.length) {
      h += '<text class="graf-eje graf-vacio" x="' + (W / 2) + '" y="' + (H / 2) + '" text-anchor="middle">Sin lecturas en este período</text>';
    } else {
      var tramo = [], prev = null;
      var salida = function () { if (tramo.length > 1) h += '<polyline class="graf-linea" points="' + tramo.join(' ') + '"/>'; tramo = []; };
      for (i = 0; i < pts.length; i++) {
        if (prev && pts[i].t - prev.t > 25 * 60) salida();
        tramo.push(X(pts[i].t).toFixed(1) + ',' + Y(pts[i].v).toFixed(1));
        prev = pts[i];
      }
      salida();
      var rad = horas <= 3 ? 6 : (horas <= 6 ? 4.5 : 3.5);
      for (i = 0; i < pts.length; i++) {
        h += '<circle class="r-' + clasificar(pts[i].v, c) + '" stroke="none" cx="' + X(pts[i].t).toFixed(1) + '" cy="' + Y(pts[i].v).toFixed(1) +
          '" r="' + (i === pts.length - 1 ? rad * 1.8 : rad) + '"/>';
      }
    }
    caja.innerHTML = h + '</svg>';

    var st = $('stats');
    if (!pts.length) { st.innerHTML = ''; return; }
    var suma = 0, mn = Infinity, mx = -Infinity, en = 0, bajo = 0, alto = 0;
    for (i = 0; i < pts.length; i++) {
      var v = pts[i].v;
      suma += v; mn = Math.min(mn, v); mx = Math.max(mx, v);
      if (v < c.low) bajo++; else if (v > c.high) alto++; else en++;
    }
    function pc(n) { return Math.round((n / pts.length) * 100) + ' %'; }
    var tiles = [['Promedio', Math.round(suma / pts.length)], ['Mínimo', mn], ['Máximo', mx],
      ['En rango', pc(en)], ['Bajo ' + c.low, pc(bajo)], ['Sobre ' + c.high, pc(alto)]];
    var sh = '';
    for (i = 0; i < tiles.length; i++) sh += '<div class="stat"><b>' + tiles[i][1] + '</b><span class="tenue">' + esc(tiles[i][0]) + '</span></div>';
    st.innerHTML = sh;
  }

  // ---------------------------------------------------------------------------
  // API para el código nativo
  // ---------------------------------------------------------------------------
  window.GV = {
    back: function () {
      var top = arriba();
      if (!top || cuerpo.className.indexOf('compacto') >= 0) return false;
      if (top === 'dlgAviso' || top === 'dlgSinWeb') return false;
      if (top === 'dlgAsistente') return asistenteAtras();
      cerrar();
      return true;
    },
    openMenu: function () { abrirMenu(); },
    setCompact: function (b) {
      E.compactoNativo = !!b;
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
    on($('btnMenu'), 'click', function (e) { e.stopPropagation(); abrirMenu(); });
    on($('vista'), 'click', function () { if (!arriba()) abrirMenu(); });
    on($('btnAceptar'), 'click', function () {
      datos.guardarPrefLocal('avisoAceptado', VERSION);
      cerrar();
      if (!cfg().configured) abrirAsistente(); else empezar();
    });
    on($('btnAvisoSalir'), 'click', function () { datos.salir(); });
    on($('asisFuente'), 'click', function (e) {
      var b = ancestro(e.target, 'data-fuente');
      if (!b) return;
      var f = b.getAttribute('data-fuente');
      if (f === 'demo') guardarYEmpezar({ source: 'demo', demoScenario: 'rango', timezone: zonaHoraria() }, null);
      else asistenteDatos(f);
    });
    on($('btnConectar'), 'click', asistenteConectar);
    on($('btnAsisAtras'), 'click', asistenteAtras);
    on($('menuItems'), 'click', function (e) {
      var b = ancestro(e.target, 'data-accion');
      if (b) accionMenu(b.getAttribute('data-accion'));
    });
    on($('escItems'), 'click', function (e) {
      var b = ancestro(e.target, 'data-esc');
      if (!b) return;
      var res = datos.guardarConfig({ demoScenario: b.getAttribute('data-esc') });
      if (res && res.ok) { E.config = res.config; E.lectura = null; E.consultado = false; }
      cerrarTodo();
      render();
      pedir(true);
    });
    on($('segFuente'), 'click', function (e) {
      var b = ancestro(e.target, 'data-fuente');
      if (b) elegirFuenteAjustes(b.getAttribute('data-fuente'));
    });
    on($('segNoche'), 'click', function (e) {
      var b = ancestro(e.target, 'data-noche');
      if (b) elegirNoche(b.getAttribute('data-noche'));
    });
    on($('segHoras'), 'click', function (e) {
      var b = ancestro(e.target, 'data-horas');
      if (b) { E.horas = parseInt(b.getAttribute('data-horas'), 10); dibujarGrafico(); }
    });
    var sws = ['ajBurn', 'ajBoot', 'ajNocheSw'];
    for (var i = 0; i < sws.length; i++) {
      on($(sws[i]), 'click', function () { ponerSwitch(this, !leerSwitch(this)); refrescarNocheVisible(); });
    }
    var desl = document.querySelectorAll('.deslizador');
    for (i = 0; i < desl.length; i++) {
      on(desl[i], 'input', function () { actualizarDeslizador(this); });
      on(desl[i], 'change', function () { actualizarDeslizador(this); });
    }
    on($('btnGuardar'), 'click', guardarAjustes);
    on($('btnAbrirPermiso'), 'click', function () { datos.abrirPermisoVentana(); });
    on($('btnPermSalir'), 'click', function () { datos.salir(); });
    on($('capa'), 'click', function (e) {
      if (ancestro(e.target, 'data-cerrar')) cerrar();
    });

    // Modo puntero vs. control remoto (el anillo de foco solo aparece con teclas)
    function puntero() { if (!E.puntero) { E.puntero = true; aplicarClasesCuerpo(); } }
    document.addEventListener('mousedown', puntero, true);
    document.addEventListener('touchstart', puntero, true);
    document.addEventListener('keydown', teclas, true);
    on(window, 'resize', function () { ajustarEscala(); aplicarClasesCuerpo(); render(); });
    document.addEventListener('visibilitychange', function () {
      if (!document.hidden && E.polling) pedir(false);
    }, false);
  }

  // Teclas por keyCode (KeyboardEvent.key no existe en Chrome 37).
  // 37-40 flechas; 19-22 D-pad sin traducir; 13/23 OK; 27 Esc; 8 Retroceso; 9 Tab; 4 Atrás.
  var DIRS = { 37: 'izq', 38: 'arr', 39: 'der', 40: 'aba', 19: 'arr', 20: 'aba', 21: 'izq', 22: 'der' };

  function teclas(e) {
    if (E.puntero) { E.puntero = false; aplicarClasesCuerpo(); }
    if (cuerpo.className.indexOf('compacto') >= 0) return;
    var kc = e.keyCode || e.which, t = e.target || {};
    var tag = t.tagName || '';
    var tipo = (t.type || '').toLowerCase();
    var enTexto = tag === 'TEXTAREA' || (tag === 'INPUT' && tipo !== 'range' && tipo !== 'button' && tipo !== 'checkbox');
    // select, range y texto usan izquierda/derecha para cambiar su valor o mover el cursor: no bloquear.
    var usaHorizontal = enTexto || tag === 'SELECT' || tipo === 'range';
    var dir = DIRS[kc];
    if (dir) {
      if (usaHorizontal && (dir === 'izq' || dir === 'der')) return;
      e.preventDefault();
      if (!arriba() && document.activeElement !== $('btnMenu')) { enfocar($('btnMenu')); return; }
      moverFoco(dir);
      return;
    }
    if (kc === 9 && arriba()) {          // el foco no sale del diálogo abierto
      var lista = enfocables($(arriba()));
      if (!lista.length) return;
      var i = lista.indexOf(document.activeElement);
      e.preventDefault();
      enfocar(lista[(i + (e.shiftKey ? -1 : 1) + lista.length) % lista.length]);
      return;
    }
    if (kc === 13 || kc === 23) {
      if (!arriba() && cfg().configured && tag !== 'BUTTON') { e.preventDefault(); abrirMenu(); return; }
      if (kc === 23 && tag === 'BUTTON') { e.preventDefault(); t.click(); }
      return;
    }
    if (kc === 27 || kc === 4 || (kc === 8 && !enTexto && tag !== 'SELECT')) {
      if (window.GV.back()) e.preventDefault();
      return;
    }
    if (kc === 93 || (kc === 77 && !enTexto)) { e.preventDefault(); abrirMenu(); }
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
    ajustarEscala();
    enlazar();
    texto('reloj', horaTxt(new Date()));
    var d = new Date();
    setTimeout(cadaMinuto, (60 - d.getSeconds()) * 1000 - d.getMilliseconds() + 30);
    E.plat = datos.plataforma() || {};
    if (E.plat.inPip) E.compactoNativo = true;
    render();
    if (!datos.disponible) {
      E.consultado = true;
      E.error = 'Versión web próximamente.';
      render();
      abrir('dlgSinWeb');
      return;
    }
    E.config = datos.leerConfig() || {};
    aplicarNoche();
    render();
    if (!datos.prefLocal('avisoAceptado')) abrirAviso();
    else if (!cfg().configured) abrirAsistente();
    else empezar();
  }

  iniciar();
})();
