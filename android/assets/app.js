/*
 * GlucoVista 2.1 — lógica de la interfaz (ES5: funciona en el WebView de Android 5.0, Chromium 37).
 * Todo acceso a datos/configuración pasa por `datos` (datos.js).
 * Expone window.GV para el código nativo: back(), openMenu(), setCompact(b), setPolling(b), nativeEvent(n).
 * Temporizadores: datos 1 vez por minuto, reloj 1 vez por minuto (alineado al cambio de minuto)
 * y uno puntual para el momento exacto en que la lectura pasa a «vieja». Nada corre en bucle.
 */
(function () {
  'use strict';

  var VERSION = '2.5.0';
  var GVL = window.GVLogica;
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
    act: { info: null, estado: null, mensaje: '', descargando: false, permiso: false },
    puntero: false,
    tema: 'viejo',
    estado: 'cargando',
    minutos: 0,
    paso: 1,
    apPrev: null,        // apariencia en edición (vista previa en vivo)
    apExtra: null,       // extras de un tema predefinido (p. ej. Velador atenúa la pantalla)
    estadoPrev: null,    // rango que se está previsualizando
    sistemaOscuro: null, // modo oscuro del sistema (Android 10+), lo informa el código nativo
    cssPersClave: '',
    alertaPrev: null     // última alerta mostrada (para enfocar «Silenciar» cuando aparece una nueva)
  };
  var TIPOS_ALERTA = [
    ['ub', 'Urgente baja', 'Glucosa en o bajo el límite de urgente baja. Activada por defecto.'],
    ['b', 'Baja', 'Glucosa bajo el límite de baja.'],
    ['a', 'Alta', 'Glucosa sobre el límite de alta.'],
    ['ua', 'Urgente alta', 'Glucosa en o sobre el límite de urgente alta.'],
    ['sindatos', 'Sin datos', 'No llegan lecturas durante un rato.'],
    ['caida', 'Caída rápida', 'La tendencia es «bajando» o «bajando muy rápido».']
  ];
  var SONIDOS = [['insistente', 'Insistente'], ['suave', 'Suave'], ['campana', 'Campana'], ['caida', 'Descendente'], ['aviso', 'Aviso corto'], ['sistema', 'Sonido del sistema']];
  var REPETIR = [[5, 'Cada 5 min'], [10, 'Cada 10 min'], [15, 'Cada 15 min'], [30, 'Cada 30 min'], [45, 'Cada 45 min'], [60, 'Cada 60 min'], [120, 'Cada 2 h']];
  var PLAZOS = [[10, 'Tras 10 min'], [15, 'Tras 15 min'], [20, 'Tras 20 min'], [30, 'Tras 30 min'], [45, 'Tras 45 min'], [60, 'Tras 60 min']];
  var CAMPOS_AP = ['appearanceMode', 'lightFrom', 'lightTo', 'style', 'palette', 'customColors', 'highContrast', 'numberSize', 'units',
    'floatSize', 'floatOpacity', 'floatPos', 'floatDx', 'floatDy'];
  var AP_DEFECTO = { appearanceMode: 'oscuro', lightFrom: '07:00', lightTo: '20:00', style: 'material', palette: 'estandar',
    customColors: '#FF4D6A,#FF9F45,#3DDC97,#FFD84D,#C48BFF', highContrast: false, numberSize: 'auto', units: 'mgdl',
    floatSize: 'mediano', floatOpacity: 72, floatPos: 'ar-izq', floatDx: -1, floatDy: -1 };
  /** Estilos: Material o iPhone como base de colores; los diseños (2.5) se dibujan sobre Material. */
  var NOMBRES_ESTILO = { material: 'Material', ios: 'iPhone', aurora: 'Aurora', instrumento: 'Instrumento', capas: 'Capas', curva: 'Curva' };
  var DISENOS = { aurora: 1, instrumento: 1, capas: 1, curva: 1 };
  function estiloBase(st) { return st === 'ios' ? 'ios' : 'material'; }
  var NOMBRES_CORTOS = { ub: 'Urgente baja', b: 'Baja', ok: 'En rango', a: 'Alta', ua: 'Urgente alta' };
  var MUESTRA_PREVIA = { ub: [48, -2], b: [63, -1], ok: [112, 0], a: [214, 1], ua: [292, 2], viejo: [131, 0] };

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

  /** Valor de glucosa usable: número finito dentro del rango físico (10–700 mg/dL), como en el nativo. */
  function valorValido(v) {
    return typeof v === 'number' && isFinite(v) && v >= 10 && v <= 700;
  }

  /** Normaliza una lectura recibida: un valor inválido (NaN, 0, texto…) se trata como «sin valor». */
  function sanear(r) {
    if (!r) return r;
    if (r.mgdl != null && !valorValido(r.mgdl)) {
      r.mgdl = null;
      r.ok = false;
      if (!r.error) r.error = 'La lectura recibida no es válida.';
    }
    if (r.time != null && (typeof r.time !== 'number' || !isFinite(r.time))) r.time = null;
    if (r.history && r.history.length) {
      var h = [];
      for (var i = 0; i < r.history.length; i++) {
        var p = r.history[i];
        if (p && typeof p.t === 'number' && isFinite(p.t) && valorValido(p.v)) h.push(p);
      }
      r.history = h;
    }
    return r;
  }

  /** Reglas 1 y 2: vigente solo con valor válido, hora legible y no más de N minutos. */
  function vigente(r, c, t) {
    if (!r || !valorValido(r.mgdl) || r.time == null) return false;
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
  /** Apariencia vigente: la que se está editando (vista previa) o la guardada. */
  function ap() {
    var a = E.apPrev || cfg(), out = {};
    for (var i = 0; i < CAMPOS_AP.length; i++) {
      var k = CAMPOS_AP[i];
      out[k] = a[k] == null ? AP_DEFECTO[k] : a[k];
    }
    return out;
  }
  function unidad() { return ap().units === 'mmol' ? 'mmol' : 'mgdl'; }
  function txtValor(mg) { return GVL.textoValor(mg, unidad()); }
  function esOscuroAhora() {
    var a = ap(), d = new Date();
    return GVL.esOscuro(a.appearanceMode, E.plat.sdk || 0, E.sistemaOscuro, d.getHours() * 60 + d.getMinutes(), a.lightFrom, a.lightTo);
  }
  function codigoPaleta(a) {
    if (a.palette === 'personalizada') return 'X';
    return GVL.PALETAS[a.palette] ? GVL.PALETAS[a.palette].codigo : 'E';
  }
  /** La paleta propia no puede estar precalculada: se generan sus reglas con la MISMA lógica del generador. */
  function asegurarCssPersonalizado(a, oscuro, ac) {
    if (a.palette !== 'personalizada') return;
    var sem = GVL.semillasDe(a), clave = sem.semillas.join(',') + oscuro + ac;
    if (E.cssPersClave === clave) return;
    var el = $('temaPers');
    if (!el) {
      el = document.createElement('style');
      el.id = 'temaPers';
      document.getElementsByTagName('head')[0].appendChild(el);
    }
    el.textContent = GVL.cssPaleta('X', sem.semillas, sem.croma, oscuro, ac);
    E.cssPersClave = clave;
  }

  function aplicarClasesCuerpo() {
    var a = ap(), oscuro = esOscuroAhora(), ac = !!a.highContrast;
    var estilo = estiloBase(a.style), cod = codigoPaleta(a);
    asegurarCssPersonalizado(a, oscuro, ac);
    var est = E.estadoPrev || E.tema;
    var c = ['e-' + estilo, GVL.claseNeutra(estilo, oscuro, ac), GVL.claseAcento(cod, oscuro, ac, est), GVL.claseFijos(cod, oscuro, ac)];
    if (!oscuro) c.push('claro');
    if (ac) c.push('ac');
    if (ac || a.palette === 'daltonismo') c.push('con-iconos');
    c.push('num-' + a.numberSize);
    if (a.units === 'mmol') c.push('u-mmol');
    var compacto = E.compactoNativo || esPantallaMini();
    if (compacto) c.push('compacto');
    // El diseño es decoración: en alto contraste manda la legibilidad. En la vista compacta (PiP)
    // cada diseño tiene una versión reducida (disenos.css).
    if (DISENOS[a.style] && !ac) c.push('d-' + a.style);
    if (E.puntero) c.push('puntero');
    var nueva = c.join(' ');
    if (cuerpo.className !== nueva) {
      var antes = cuerpo.className.match(/\bd-\w+/), despues = nueva.match(/\bd-\w+/);
      cuerpo.className = nueva;
      if (String(antes) !== String(despues) || (antes && nueva.indexOf('compacto') >= 0)) ajustarValor();   // el diseño cambia el espacio del número
    }
  }

  function ponerIcono(use, estado) {
    use.setAttributeNS('http://www.w3.org/1999/xlink', 'href', '#i-r-' + (NOMBRES_CORTOS[estado] ? estado : 'ok'));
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
    var col = $('colCompacta');
    if (col.offsetWidth) anchoDisp -= col.offsetWidth + parseFloat(window.getComputedStyle(col).marginLeft);   // vista compacta: columna al lado
    var extras = ['sub', 'avisoViejo'];
    for (var i = 0; i < extras.length; i++) {
      var el = $(extras[i]);
      if (el.offsetHeight) {
        var m = window.getComputedStyle(el);
        altoDisp -= el.offsetHeight + parseFloat(m.marginTop);
      }
    }
    if (cuerpo.className.indexOf('d-instrumento') >= 0 && cuerpo.className.indexOf('compacto') < 0) {
      // Instrumento: el número va dentro del dial (cuadrado centrado en la tarjeta)
      var lado = Math.min(hero.clientWidth, hero.clientHeight);
      anchoDisp = Math.min(anchoDisp, lado * 0.6);
      altoDisp = Math.min(altoDisp, lado * 0.4);
    }
    lec.style.fontSize = '100px';
    var ancho100 = lec.scrollWidth;
    if (!ancho100) return;
    var porAncho = 100 * anchoDisp * 0.97 / ancho100;
    var porAlto = altoDisp / (unidad() === 'mmol' ? 1.08 : 0.92);
    var tope = { auto: 0.62, grande: 0.72, enorme: 0.82 }[ap().numberSize] || 0.62;
    var tam = Math.max(24, Math.min(porAncho, porAlto, window.innerHeight * tope));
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
      h += '<text class="gauge-et" x="' + q[0].toFixed(1) + '" y="' + (q[1] + 5).toFixed(1) + '" text-anchor="middle">' + txtValor(umbrales[j]) + '</text>';
    }
    if (valor != null) {
      var m = punto(s(valor), R);
      h += '<circle class="gauge-marca" cx="' + m[0].toFixed(1) + '" cy="' + m[1].toFixed(1) + '" r="9" stroke-width="4"/>';
    }
    $('gauge').innerHTML = h + '</svg>';
  }

  /** Instrumento: dial de 270° con los cinco rangos y un marcador en el valor. */
  function anguloDial(f) { var a = (135 + 270 * f) * Math.PI / 180; return a; }
  function puntoDial(f, r) { var a = anguloDial(f); return [100 + r * Math.cos(a), 100 + r * Math.sin(a)]; }
  function pintarDial(c, valor) {
    var s = escala(c), R = 78, claves = ['ub', 'b', 'ok', 'a', 'ua'], ini = 0;
    var h = '<svg viewBox="0 0 200 200" preserveAspectRatio="xMidYMid meet">';
    for (var i = 0; i < 5; i++) {
      var fin = ini + PESOS[i] / 100;
      var a = ini + (i ? 0.006 : 0), b = fin - (i < 4 ? 0.006 : 0);
      var p1 = puntoDial(a, R), p2 = puntoDial(b, R), grande = (b - a) * 270 > 180 ? 1 : 0;
      h += '<path class="r-' + claves[i] + '" d="M' + p1[0].toFixed(1) + ' ' + p1[1].toFixed(1) + ' A' + R + ' ' + R + ' 0 ' + grande +
        ' 1 ' + p2[0].toFixed(1) + ' ' + p2[1].toFixed(1) + '" fill="none" stroke-width="9" stroke-linecap="butt"/>';
      ini = fin;
    }
    var umbrales = [c.urgLow, c.low, c.high, c.urgHigh];
    for (var j = 0; j < umbrales.length; j++) {
      var f = s(umbrales[j]), t1 = puntoDial(f, R - 7), t2 = puntoDial(f, R - 13), q = puntoDial(f, R + 14);
      h += '<line class="dial-tic" x1="' + t1[0].toFixed(1) + '" y1="' + t1[1].toFixed(1) + '" x2="' + t2[0].toFixed(1) + '" y2="' + t2[1].toFixed(1) + '"/>' +
        '<text class="gauge-et dial-et" x="' + q[0].toFixed(1) + '" y="' + (q[1] + 3).toFixed(1) + '" text-anchor="middle">' + txtValor(umbrales[j]) + '</text>';
    }
    if (valor != null) {
      var m = puntoDial(s(valor), R);
      h += '<circle class="dial-marca gauge-marca" cx="' + m[0].toFixed(1) + '" cy="' + m[1].toFixed(1) + '" r="8" stroke-width="3"/>';
    }
    $('dial').innerHTML = h + '</svg>';
  }

  /** Curva: las últimas 3 horas como fondo de la tarjeta principal (área y línea del color del rango). */
  function pintarCurvaFondo(pts, c, t) {
    if (pts.length < 2) { $('curvaFondo').innerHTML = ''; return; }
    var t0 = t - 3 * 3600, maxV = 300, i;
    for (i = 0; i < pts.length; i++) if (pts[i].v + 20 > maxV) maxV = Math.min(450, pts[i].v + 20);
    function X(tt) { return ((tt - t0) / (3 * 3600)) * 300; }
    function Y(v) { return 99 - ((Math.max(40, Math.min(maxV, v)) - 40) / (maxV - 40)) * 62; }
    var h = '<svg viewBox="0 0 300 100" preserveAspectRatio="none"><defs><linearGradient id="curvaGrad" x1="0" y1="0" x2="0" y2="1">' +
      '<stop offset="0" stop-color="currentColor" stop-opacity=".38"/><stop offset="1" stop-color="currentColor" stop-opacity="0"/></linearGradient></defs>' +
      '<rect class="curva-banda" x="0" width="300" y="' + Y(c.high).toFixed(1) + '" height="' + (Y(c.low) - Y(c.high)).toFixed(1) + '"/>' +
      '<line class="curva-lim" vector-effect="non-scaling-stroke" x1="0" x2="300" y1="' + Y(c.high).toFixed(1) + '" y2="' + Y(c.high).toFixed(1) + '"/>' +
      '<line class="curva-lim" vector-effect="non-scaling-stroke" x1="0" x2="300" y1="' + Y(c.low).toFixed(1) + '" y2="' + Y(c.low).toFixed(1) + '"/>';
    var tramo = [], prev = null;
    function salida() {
      if (tramo.length > 1) {
        var x0 = tramo[0].split(',')[0], x1 = tramo[tramo.length - 1].split(',')[0];
        h += '<polygon class="curva-area" fill="url(#curvaGrad)" points="' + x0 + ',100 ' + tramo.join(' ') + ' ' + x1 + ',100"/>' +
          '<polyline class="curva-linea" vector-effect="non-scaling-stroke" points="' + tramo.join(' ') + '"/>';
      }
      tramo = [];
    }
    for (i = 0; i < pts.length; i++) {
      if (prev && pts[i].t - prev.t > 25 * 60) salida();
      tramo.push(X(pts[i].t).toFixed(1) + ',' + Y(pts[i].v).toFixed(1));
      prev = pts[i];
    }
    salida();
    $('curvaFondo').innerHTML = h + '</svg>';
  }

  function pintarSpark(r, c, t) {
    var pts = [];
    var hist = r && r.history ? r.history : [];
    for (var i = 0; i < hist.length; i++) if (hist[i].t >= t - 3 * 3600 && hist[i].t <= t + 600) pts.push(hist[i]);
    pintarCurvaFondo(pts, c, t);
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

    texto('valor', txtValor(r && r.mgdl != null ? r.mgdl : null));
    texto('unidad', GVL.nombreUnidad(unidad()));
    ponerIcono($('rangoIco'), estado);
    $('flecha').innerHTML = normal ? svgFlecha(r.trend) : '';
    texto('tendTxt', normal && r.trend != null && r.trendText ? ' · ' + r.trendText : '');
    texto('rango', normal ? NOMBRES_RANGO[estado] : (estado === 'cargando' ? 'Cargando…' : ''));
    texto('edad', normal ? textoEdad(m) : '');
    texto('rangoCompacto', normal ? NOMBRES_CORTOS[estado] : (estado === 'cargando' ? 'Cargando…' : 'Sin datos'));
    texto('edadCompacta', normal || estado === 'viejo' ? (m == null ? 'hora desconocida' : textoEdad(m)) : '');

    var aviso = '', titulo = 'Sin datos recientes';
    if (estado === 'viejo' && compacto) aviso = 'Sin datos · ' + (m == null ? 'hora desconocida' : textoEdad(m));
    else if (estado === 'viejo') aviso = (m == null ? 'no se pudo leer la hora de la última lectura' : 'última lectura ' + textoEdad(m)) + ' · ' + txtValor(r.mgdl) + ' ' + GVL.nombreUnidad(unidad());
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

    if (c.urgLow != null) { pintarIndicador(c, normal ? r.mgdl : null); pintarDial(c, normal ? r.mgdl : null); }
    pintarSpark(r, c, t);
    document.title = normal ? txtValor(r.mgdl) + ' ' + (r.arrow || '') + ' · GlucoVista' : 'GlucoVista';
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
    aplicarClasesCuerpo();   // modo automático por horario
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

  /** Atenuación vigente ahora (con la vista previa de Apariencia, si hay): { activo, modo, nivel, desde, hasta }. */
  function nocheEfectiva() {
    var c = cfg(), activo = false;
    if (E.apPrev && E.apExtra) c = { nightMode: E.apExtra.nightMode, nightLevel: E.apExtra.nightLevel, nightFrom: c.nightFrom, nightTo: c.nightTo };   // vista previa de un tema
    if (c.nightMode === 'on') activo = true;
    else if (c.nightMode === 'auto') {
      var d = new Date(), mins = d.getHours() * 60 + d.getMinutes();
      var a = minDe(c.nightFrom, 22 * 60), b = minDe(c.nightTo, 7 * 60);
      activo = a <= b ? (mins >= a && mins < b) : (mins >= a || mins < b);
    }
    return { activo: activo, modo: c.nightMode, nivel: Math.min(90, num(c.nightLevel, 60)), desde: c.nightFrom || '22:00', hasta: c.nightTo || '07:00' };
  }

  function aplicarNoche() {
    var n = nocheEfectiva();
    $('atenuar').style.opacity = n.activo ? n.nivel / 100 : 0;
    if (E.apPrev) avisoAtenuada(n);
  }

  /** En Apariencia: la atenuación queda debajo de los diálogos, así que se avisa aquí que la pantalla principal se verá oscura. */
  function avisoAtenuada(n) {
    var box = $('apAtenuada');
    box.hidden = !n.activo;
    if (!n.activo) return;
    texto('apAtenuadaTxt', (n.modo === 'on' ? 'La pantalla principal está atenuada siempre al ' + n.nivel + ' %' :
      'La pantalla principal está atenuada al ' + n.nivel + ' % (de ' + n.desde + ' a ' + n.hasta + ')') +
      ': al cerrar este menú se verá oscura aunque el brillo del teléfono esté al máximo.');
  }

  /**
   * La atenuación de Velador (siempre, 75 %) es parte de ese tema: si la apariencia deja de ser Velador
   * por cualquier camino (otro tema, estilo, modo o paleta), se quita; si se vuelve a Velador, se repone lo guardado.
   */
  function atenuacionDeVelador(p) {
    var vel = null;
    for (var i = 0; i < GVL.PRESETS.length; i++) if (GVL.PRESETS[i].id === 'velador') vel = GVL.PRESETS[i].ap;
    if (!vel) return;
    var esVelador = true;
    for (var k in vel) if (vel.hasOwnProperty(k) && k !== 'nightMode' && k !== 'nightLevel' && p[k] !== vel[k]) esVelador = false;
    var ef = E.apExtra || cfg();
    if (esVelador) { if (E.apExtra && E.apExtra.auto) E.apExtra = null; }
    else if (ef.nightMode === 'on' && num(ef.nightLevel, 60) === vel.nightLevel) E.apExtra = { nightMode: 'off', nightLevel: num(cfg().nightLevel, 60), auto: true };
  }

  function quitarAtenuacion() {
    E.apExtra = { nightMode: 'off', nightLevel: num(cfg().nightLevel, 60) };
    aplicarNoche();
    toast('Sin atenuación. Toca Guardar para conservarlo.', 3000);
    enfocar($('btnGuardarAp'));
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
      sanear(r);
      if (r.mgdl != null) {
        // Regla 3: si falla, el nativo devuelve la última válida; igual se guarda aquí.
        if (!E.lectura || r.ok || r.time == null || E.lectura.time == null || r.time >= E.lectura.time || r.source !== E.lectura.source) E.lectura = r;
      }
      E.error = r.ok ? null : (r.error || 'No se pudo leer la glucosa.');
      render();
      actualizarAlerta();
    });
  }

  // ---------------------------------------------------------------------------
  // Alerta activa (la decide y la hace sonar el código nativo; aquí solo se muestra)
  // ---------------------------------------------------------------------------
  function actualizarAlerta() {
    var st = datos.estadoAlertas() || {}, caja = $('alerta');
    if (!st.activa) {
      caja.hidden = true;
      E.alertaPrev = null;
      pintarChipAct();
      return;
    }
    $('chipAct').hidden = true;          // nunca compite con una alerta de glucosa
    var silenciada = !!st.silenciada && st.silenciadoHasta > ahora();
    var entendida = !silenciada && !!st.entendida && (!st.entendidaHasta || st.entendidaHasta > ahora());
    caja.className = 'alerta ' + (st.color === 'viejo' || !st.color ? 'alerta-neutra' : 'fondo-' + st.color);
    texto('alertaTit', st.nombre || 'Alerta');
    var detalle = st.mensaje || '';
    if (st.nombre && detalle.indexOf(st.nombre + ': ') === 0) detalle = detalle.substring(st.nombre.length + 2);   // el título ya lo dice
    if (silenciada) detalle += ' · silenciada hasta ' + horaTxt(new Date(st.silenciadoHasta * 1000));
    else if (entendida) detalle += st.entendidaHasta ? ' · entendida: si sigue baja vuelve a sonar a las ' + horaTxt(new Date(st.entendidaHasta * 1000)) :
      ' · entendida: no vuelve a sonar hasta que termine';
    else if (st.repiteMin) detalle += ' · se repite cada ' + st.repiteMin + ' min';
    texto('alertaMsg', detalle);
    $('alertaIco').setAttributeNS('http://www.w3.org/1999/xlink', 'href', silenciada || entendida ? '#i-silencio' : '#i-campana');
    $('btnEntendido').hidden = silenciada || entendida;
    $('btnSil30').hidden = silenciada;
    $('btnSil15').hidden = silenciada;
    $('btnSil60').hidden = silenciada;
    $('btnReanudar').hidden = !silenciada;
    var nueva = caja.hidden || E.alertaPrev !== st.activa;
    caja.hidden = false;
    if (nueva && !silenciada && !entendida && !arriba()) enfocar($('btnEntendido'));   // OK del control remoto = Entendido
    E.alertaPrev = st.activa;
    ajustarValor();
  }

  function silenciar(min) {
    datos.silenciarAlertas(min);
    actualizarAlerta();
    toast('Alertas silenciadas ' + min + ' min', 2500);
    if ($('alerta').hidden || $('btnReanudar').hidden) enfocar($('btnMenu')); else enfocar($('btnReanudar'));
  }

  function entendido() {
    var ub = (datos.estadoAlertas() || {}).activa === 'ub';
    datos.entenderAlertas();
    actualizarAlerta();
    toast(ub ? 'Entendido. Si sigue baja, vuelve a sonar en 30 min' : 'Entendido. No vuelve a sonar hasta que termine', 3500);
    enfocar($('alerta').hidden ? $('btnMenu') : $('btnSil30'));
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
    if (id === 'dlgAlertas') datos.pararSonido();
    if (id === 'dlgApariencia' && E.apPrev) {   // cancelar: volver a la apariencia guardada
      E.apPrev = null;
      E.apExtra = null;
      E.estadoPrev = null;
      aplicarClasesCuerpo();
      aplicarNoche();
      render();
    }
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
    var txt = inp.getAttribute('data-orig') != null && unidad() === 'mmol' ? (Math.round(v * 10) / 10).toFixed(1).replace('.', ',') : String(v);
    if (et) et.textContent = txt + (inp.getAttribute('data-sufijo') || '');
  }
  // [min, max, paso] en mg/dL y [min, max] en mmol/L
  var RANGOS_DESL = { ajUB: [40, 90, 1, 2.2, 5.0], ajB: [55, 120, 1, 3.0, 6.7], ajA: [120, 300, 5, 6.7, 16.7], ajUA: [160, 400, 5, 8.9, 22.2] };
  function ponerRango(id, mg) {
    var inp = $(id), d = RANGOS_DESL[id];
    inp.setAttribute('data-orig', mg);
    if (unidad() === 'mmol') {
      var v = GVL.aMmol(mg);
      inp.step = '0.1';
      inp.min = Math.min(d[3], v);
      inp.max = Math.max(d[4], v);
      inp.value = v;
    } else {
      inp.step = d[2];
      inp.min = Math.min(d[0], mg);
      inp.max = Math.max(d[1], mg);
      inp.value = mg;
    }
    actualizarDeslizador(inp);
  }
  function leerRango(id) {
    var inp = $(id);
    return GVL.rangoAMgdl(parseFloat(inp.value), unidad(), parseInt(inp.getAttribute('data-orig'), 10));
  }
  function ponerRangos() {
    var c = cfg();
    texto('tRangos', 'Rangos (' + GVL.nombreUnidad(unidad()) + ')');
    ponerRango('ajUB', num(c.urgLow, 55));
    ponerRango('ajB', num(c.low, 70));
    ponerRango('ajA', num(c.high, 180));
    ponerRango('ajUA', num(c.urgHigh, 250));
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
        (c.hasLluPassword ? '(sin cambios)' : 'Contraseña de LibreLinkUp') + '">');
      h += campo('Región', '<select data-k="lluRegion">' + opciones(REGIONES, c.lluRegion || 'auto') + '</select>');
      h += '<p class="ayuda tenue">Usa una cuenta de <b>seguidor</b> de LibreLinkUp (la que recibe la invitación del paciente), no la cuenta principal del paciente.' +
        (c.hasLluPassword ? ' Si cambias el correo o la región, escribe la contraseña de nuevo.' : '') + '</p>';
    } else if (fuente === 'ns') {
      h += campo('Dirección de Nightscout', '<input data-k="nsUrl" type="url" spellcheck="false" autocomplete="off" value="' + esc(c.nsUrl || '') + '" placeholder="https://mi-nightscout.ejemplo.cl">');
      h += campo('Token de lectura (opcional)', '<input data-k="nsToken" type="password" spellcheck="false" autocomplete="off" value="" placeholder="' +
        (c.hasNsToken ? '(sin cambios)' : 'lector-abc123…') + '">');
      h += '<p class="ayuda aviso-http" hidden>Con http:// los datos viajan sin cifrar. Por seguridad, el token solo se envía por http:// dentro de tu red local (192.168.x.x, 10.x.x.x o nombres .local); para lo demás usa https://.</p>';
      h += '<p class="ayuda tenue">Con o sin https:// y con o sin «/» al final.' +
        (c.hasNsToken ? ' Si cambias la dirección, escribe el token de nuevo: nunca se envía a una dirección distinta.' : '') + '</p>';
    } else if (fuente === 'demo') {
      h += campo('Escenario', '<select data-k="demoScenario">' + opciones(ESCENARIOS, c.demoScenario || 'rango') + '</select>');
      h += '<p class="ayuda tenue">Datos simulados. La pantalla muestra «DEMO» todo el tiempo.</p>';
    }
    if (conNombre) {
      h += campo('Nombre a mostrar (opcional)', '<input data-k="patientName" type="text" maxlength="30" autocomplete="off" value="' + esc(c.patientName || '') + '" placeholder="Por ejemplo: Abuela Rosa">');
    }
    cont.innerHTML = h;
    var u = cont.querySelector('[data-k="nsUrl"]');
    if (u) revisarHttp(u);
  }

  /** Aviso bajo la dirección de Nightscout cuando se escribe http://. */
  function revisarHttp(inp) {
    var av = inp.parentNode && inp.parentNode.parentNode ? inp.parentNode.parentNode.querySelector('.aviso-http') : null;
    if (av) av.hidden = !/^\s*http:\/\//i.test(inp.value || '');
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

  // ---------------------------------------------------------------------------
  // Miniatura automática en teléfonos (2.5.0)
  // ---------------------------------------------------------------------------
  /** El usuario cerró la miniatura con la cruz: ofrece (una sola vez) que no se abra sola. */
  function ofrecerSinMiniatura() {
    if (E.plat.isTv || !E.plat.autoMini || !cfg().configured || E.compactoNativo || E.pila.length) return;
    if (datos.prefLocal('ofertaMini')) return;
    texto('miniNotifTxt', E.plat.notifEnabled ? 'La notificación con la glucosa sigue en la barra. Puedes cambiarlo cuando quieras en Ajustes → «Miniatura automática al salir».' :
      'Puedes cambiarlo cuando quieras en Ajustes → «Miniatura automática al salir». «Modo miniatura ahora» sigue en el menú.');
    abrir('dlgMini', $('btnMiniNo'));
  }
  function responderMiniatura(apagar) {
    datos.guardarPrefLocal('ofertaMini', apagar ? 'apagada' : 'seguir');
    if (apagar) {
      var res = datos.guardarConfig({ autoMini: false });
      if (res && res.ok) { E.plat.autoMini = false; E.config = res.config; }
    }
    cerrar();
    toast(apagar ? 'Listo: al salir, GlucoVista ya no pasa a la miniatura' : 'Sigue igual: al salir pasa a la miniatura', 3500);
  }
  /** La 2.5.0 apagó la miniatura automática en este teléfono: se avisa una vez. */
  function avisarMiniApagada() {
    if (!E.plat.autoMiniApagada250 || datos.prefLocal('avisoMini250')) return;
    datos.guardarPrefLocal('avisoMini250', '1');
    toast('Al salir, GlucoVista ya no pasa a la miniatura: la notificación muestra la glucosa. Puedes activarla de nuevo en Ajustes.', 7000);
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
    var primerUso = !cfg().configured;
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
    if (primerUso) terminarPrimerUso();
    return true;
  }

  /**
   * Fin del primer uso: en teléfonos/tablets se activa la notificación con la glucosa (el nativo
   * decide; en TV o si ya estaba configurada no hace nada). En Android 13+ se explica antes de que
   * el sistema pida el permiso.
   */
  function terminarPrimerUso() {
    var r = datos.primerUsoTerminado(false);
    if (r === 'activada') toast('Notificación con la glucosa activada: el valor queda en la barra. Puedes quitarla en el menú.', 5000);
    else if (r === 'explicar') abrir('dlgNotif', $('btnNotifSi'));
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
      sanear(r);
      if (!r || !r.ok) {
        btn.disabled = false;
        texto('btnConectar', 'Probar y conectar');
        mostrarResultado(el, 'error', esc((r && r.error) || 'No se pudo conectar.'));
        enfocar(btn);
        return;
      }
      clase($('paso3'), 'on', true);
      mostrarResultado(el, 'ok', '✓ Conectado' + (r.patient ? ' a <b>' + esc(r.patient) + '</b>' : '') +
        (r.mgdl != null ? '. Última lectura: <b>' + esc(txtValor(r.mgdl) + ' ' + GVL.nombreUnidad(unidad())) + '</b> (' + esc(textoEdad(edadMin(r, ahora()))) + ').' : '.'));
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

  function textoNotif(p) {
    if (p.notifEnabled) return 'Activada: valor, flecha y antigüedad en la barra y en la pantalla de bloqueo';
    if (p.notifDenied) return 'Sin permiso de notificaciones: toca para abrir los ajustes del sistema y permitirlas';
    return 'Desactivada: toca para ver el valor en la barra sin abrir la app';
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
    texto('notifSub', textoNotif(E.plat));
    $('itemEscenario').hidden = cfg().source !== 'demo';
    var esc0 = null;
    for (var i = 0; i < ESCENARIOS.length; i++) if (ESCENARIOS[i][0] === cfg().demoScenario) esc0 = ESCENARIOS[i];
    texto('escSub', esc0 ? esc0[1] : '');
    $('itemSalir').hidden = !E.plat.canExit;
    $('itemAct').hidden = E.plat.platform !== 'android';
    texto('actuSub', textoActMenu());
    var r = E.lectura;
    texto('actSub', r && r.fetchedAt ? 'Última consulta: ' + horaTxt(new Date(r.fetchedAt * 1000)) : 'Pedir una lectura nueva');
    abrir('dlgMenu');
  }

  function accionMenu(a) {
    if (a === 'grafico') { abrir('dlgGrafico', document.querySelector('#segHoras [data-horas="' + E.horas + '"]')); dibujarGrafico(); }
    else if (a === 'ajustes') abrirAjustes();
    else if (a === 'apariencia') abrirApariencia();
    else if (a === 'alertas') abrirAlertas();
    else if (a === 'mini') { cerrarTodo(); datos.modoMiniatura(); }
    else if (a === 'notif') {
      var nuevo = !E.plat.notifEnabled;
      if (nuevo && E.plat.notifDenied) {
        // Ya se rechazó el permiso: Android no vuelve a preguntar; se abren sus ajustes.
        toast('Permite las notificaciones de GlucoVista en los ajustes del sistema y vuelve a activarla aquí.', 6000);
        datos.abrirAjustesNotificaciones();
        return;
      }
      datos.notificacion(nuevo);
      E.plat.notifEnabled = nuevo;
      ponerSwitch($('itemNotif'), nuevo);
      texto('notifSub', textoNotif(E.plat));
      toast(nuevo ? 'Notificación con la glucosa: activada' : 'Notificación con la glucosa: desactivada');
    }
    else if (a === 'escenario') abrirEscenarios();
    else if (a === 'actualizar') { cerrarTodo(); toast('Actualizando…', 1500); pedir(true); }
    else if (a === 'actualizaciones') abrirActualizaciones(false);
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

  function textoAjAct() {
    return E.ajAct === 'manual' ? 'Solo cuando pulses «Buscar actualizaciones». Nunca se instala nada sin que lo pidas.'
      : 'Una vez al día, al abrir la app. Si hay una versión nueva aparece un aviso; nunca se instala nada sin que lo pidas.';
  }

  function textoAutoMini(p) {
    var modo = p.miniMode === 'pip' ? 'Picture-in-Picture' : 'la ventana flotante';
    return 'Al salir (Inicio, otra app o Atrás) pasa sola a ' + modo + '. Desactivada, funciona como cualquier app; «Modo miniatura ahora» sigue en el menú.';
  }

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
    ponerRangos();
    ponerDeslizador('ajNivel', num(c.nightLevel, 60));
    ponerSwitch($('ajBurn'), c.burnIn !== false);
    marcarSegmento($('segAct'), 'data-act', E.plat.updateMode === 'manual' ? 'manual' : 'auto');
    E.ajAct = E.plat.updateMode === 'manual' ? 'manual' : 'auto';
    $('ajAct').hidden = E.plat.platform !== 'android';
    texto('ajActSub', textoAjAct());
    ponerSwitch($('ajAutoMini'), !!E.plat.autoMini);
    $('ajAutoMini').hidden = E.plat.platform !== 'android';
    texto('ajAutoMiniSub', textoAutoMini(E.plat));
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
    E.olvidarPend = false;
    texto('btnOlvidar', 'Olvidar cuenta');
    $('ajOlvidar').hidden = !c.configured || (!c.lluEmail && !c.hasLluPassword && !c.nsUrl && !c.hasNsToken);
    abrir('dlgAjustes', document.querySelector('#segFuente .seg.on'));
  }

  /** «Olvidar cuenta»: dos pulsaciones (la primera pide confirmar), luego vuelve al asistente. */
  function olvidarCuenta() {
    if (!E.olvidarPend) {
      E.olvidarPend = true;
      texto('btnOlvidar', 'Pulsa otra vez para borrar');
      clearTimeout(E.tOlvidar);
      E.tOlvidar = setTimeout(function () { E.olvidarPend = false; texto('btnOlvidar', 'Olvidar cuenta'); }, 6000);
      return;
    }
    clearTimeout(E.tOlvidar);
    E.olvidarPend = false;
    var res = datos.olvidarCuenta();
    if (!res || !res.ok) { mostrarResultado($('ajResultado'), 'error', esc((res && res.error) || 'No se pudo borrar la cuenta.')); return; }
    E.config = res.config;
    E.lectura = null; E.error = null; E.consultado = false;
    cerrarTodo();
    render();
    actualizarAlerta();
    toast('Cuenta olvidada: se borraron la contraseña, el token y la sesión');
    abrirAsistente();
  }

  function guardarAjustes() {
    var c = cfg(), el = $('ajResultado'), btn = $('btnGuardar');
    var cambios = leerCampos($('ajCampos'));
    cambios.source = E.ajFuente;
    cambios.patientName = $('ajNombre').value;
    cambios.staleMin = num($('ajViejo').value, c.staleMin);
    cambios.urgLow = leerRango('ajUB');
    cambios.low = leerRango('ajB');
    cambios.high = leerRango('ajA');
    cambios.urgHigh = leerRango('ajUA');
    cambios.nightMode = leerSwitch($('ajNocheSw')) ? E.ajNoche : 'off';
    cambios.nightFrom = $('ajDesde').value;
    cambios.nightTo = $('ajHasta').value;
    cambios.nightLevel = num($('ajNivel').value, 60);
    cambios.burnIn = leerSwitch($('ajBurn'));
    cambios.openOnBoot = leerSwitch($('ajBoot'));
    if (E.plat.platform === 'android') { cambios.autoMini = leerSwitch($('ajAutoMini')); cambios.updateMode = E.ajAct; }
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
      if (cambios.autoMini != null) E.plat.autoMini = cambios.autoMini;
      if (cambios.updateMode) E.plat.updateMode = cambios.updateMode;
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
      sanear(r);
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
      h += '<text class="graf-eje" x="' + (L - 10) + '" y="' + (Y(lims[i]) + 7).toFixed(1) + '" text-anchor="end">' + txtValor(lims[i]) + '</text>';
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
    var tiles = [['Promedio', txtValor(Math.round(suma / pts.length))], ['Mínimo', txtValor(mn)], ['Máximo', txtValor(mx)],
      ['En rango', pc(en)], ['Bajo ' + txtValor(c.low), pc(bajo)], ['Sobre ' + txtValor(c.high), pc(alto)]];
    var sh = '';
    for (i = 0; i < tiles.length; i++) sh += '<div class="stat"><b>' + tiles[i][1] + '</b><span class="tenue">' + esc(tiles[i][0]) + '</span></div>';
    st.innerHTML = sh;
  }

  // ---------------------------------------------------------------------------
  // Alertas (ajustes)
  // ---------------------------------------------------------------------------
  function abrirAlertas() {
    var c = cfg(), al = c.alerts || {}, h = '';
    E.plat = datos.plataforma() || {};
    var sonidos = E.plat.ringtonePicker ? SONIDOS : SONIDOS.slice(0, 5);
    for (var i = 0; i < TIPOS_ALERTA.length; i++) {
      var t = TIPOS_ALERTA[i], a = al[t[0]] || {};
      h += '<div class="al-tipo">' +
        '<button class="item item-sw" type="button" data-al="' + t[0] + '" role="switch" aria-checked="' + (a.on ? 'true' : 'false') + '">' +
        '<svg class="item-ico"><use xlink:href="#i-' + (t[0] === 'sindatos' ? 'reloj' : t[0] === 'caida' ? 'r-ub' : 'campana') + '"/></svg>' +
        '<span class="item-txt"><span class="item-tit">' + t[1] + '</span><span class="supporting">' + t[2] + '</span></span>' +
        '<span class="sw' + (a.on ? ' on' : '') + '"><span class="sw-pista"><span class="sw-bola"></span></span></span></button>' +
        '<div class="al-opciones" id="alOp-' + t[0] + '"' + (a.on ? '' : ' hidden') + '><div class="fila-2">' +
        campo('Sonido', '<select data-al-son="' + t[0] + '">' + opciones(sonidos, a.sound || 'insistente') + '</select>') +
        campo(t[0] === 'ub' ? 'Repetir mientras siga' : 'Volver a avisar', '<select data-al-rep="' + t[0] + '">' + opcionesNum(REPETIR, a['repeat'] || 30) + '</select>') +
        (t[0] === 'sindatos' ? campo('Avisar', '<select id="alPlazo">' + opcionesNum(PLAZOS, c.alertNoDataMin || 20) + '</select>') : '') +
        '</div><button class="btn btn-tonal" type="button" data-al-probar="' + t[0] + '">Probar</button></div></div>';
    }
    $('alTipos').innerHTML = h;
    ponerDeslizador('alVol', c.alertVolume == null ? 80 : c.alertVolume);
    $('alSistema').hidden = !E.plat.ringtonePicker;
    texto('alSistemaSub', c.hasSystemSound ? 'Ya elegiste uno (toca para cambiarlo)' : 'Elegir uno para usar con «Sonido del sistema»');
    ponerSwitch($('alQuiet'), !!c.alertQuiet);
    llenarHoras($('alDesde'), c.alertQuietFrom || '23:00');
    llenarHoras($('alHasta'), c.alertQuietTo || '07:00');
    $('alQuietHoras').hidden = !c.alertQuiet;
    $('alPantallaSec').hidden = !E.plat.screenOffAlerts;
    texto('alSinPantalla', E.plat.screenOffAlerts
      ? 'Con la pantalla apagada no suenan, salvo que actives esa opción más abajo y la «Notificación con la glucosa».'
      : 'Con el TV apagado o en reposo no suenan, ni siquiera la urgente baja.');
    ponerSwitch($('alPantalla'), !!c.alertScreenOff);
    $('alResultado').hidden = true;
    abrir('dlgAlertas', document.querySelector('#alTipos [data-al="ub"]'));
  }

  function opcionesNum(lista, actual) {
    var h = '', hay = false;
    for (var i = 0; i < lista.length; i++) {
      var sel = lista[i][0] === +actual;
      hay = hay || sel;
      h += '<option value="' + lista[i][0] + '"' + (sel ? ' selected' : '') + '>' + esc(lista[i][1]) + '</option>';
    }
    if (!hay) h += '<option value="' + (+actual) + '" selected>Cada ' + (+actual) + ' min</option>';
    return h;
  }

  function guardarAlertas() {
    var alerts = {};
    for (var i = 0; i < TIPOS_ALERTA.length; i++) {
      var k = TIPOS_ALERTA[i][0];
      alerts[k] = {
        on: leerSwitch(document.querySelector('#alTipos [data-al="' + k + '"]')),
        sound: document.querySelector('[data-al-son="' + k + '"]').value,
        repeat: parseInt(document.querySelector('[data-al-rep="' + k + '"]').value, 10)
      };
    }
    var cambios = {
      alerts: alerts, alertVolume: num($('alVol').value, 80), alertNoDataMin: num($('alPlazo').value, 20),
      alertQuiet: leerSwitch($('alQuiet')), alertQuietFrom: $('alDesde').value, alertQuietTo: $('alHasta').value,
      alertScreenOff: leerSwitch($('alPantalla'))
    };
    var res = datos.guardarConfig(cambios);
    if (!res || !res.ok) { mostrarResultado($('alResultado'), 'error', esc((res && res.error) || 'No se pudo guardar.')); return; }
    E.config = res.config;
    cerrar();
    toast(cambios.alertScreenOff && !E.plat.notifEnabled ? 'Alertas guardadas. Activa «Notificación con la glucosa» para las alertas con la pantalla apagada.' : 'Alertas guardadas', 4000);
  }

  // ---------------------------------------------------------------------------
  // Apariencia (vista previa en vivo)
  // ---------------------------------------------------------------------------
  function abrirApariencia() {
    E.plat = datos.plataforma() || {};
    E.apPrev = ap();
    E.apExtra = null;
    E.estadoPrev = E.tema && (NOMBRES_CORTOS[E.tema] || E.tema === 'viejo') ? E.tema : 'ok';
    llenarHoras($('apDesde'), E.apPrev.lightFrom);
    llenarHoras($('apHasta'), E.apPrev.lightTo);
    var h = '';
    for (var i = 0; i < GVL.PRESETS.length; i++) {
      var t = GVL.PRESETS[i], a = t.ap;
      h += '<button type="button" class="preset" data-preset="' + i + '"><b>' + esc(t.nombre) + '</b><small class="tenue">' +
        (NOMBRES_ESTILO[a.style] || 'Material') + ' · ' + (a.appearanceMode === 'claro' ? 'claro' : 'oscuro') +
        (a.highContrast ? ' · alto contraste' : '') + (a.palette !== 'estandar' ? ' · ' + GVL.PALETAS[a.palette].nombre.toLowerCase() : '') +
        (a.nightMode === 'on' ? ' · muy tenue' : '') + '</small></button>';
    }
    $('presets').innerHTML = h;
    $('apResultado').hidden = true;
    refrescarApariencia(false);
    abrir('dlgApariencia', document.querySelector('#segPrev .seg.on'));
    pintarVentanaPrevia();          // ya visible: la vista previa puede medir su caja
  }

  function refrescarApariencia(conservarEditor) {
    var p = E.apPrev;
    marcarSegmento($('segModo'), 'data-modo', p.appearanceMode);
    marcarSegmento($('segEstilo'), 'data-estilo', p.style);
    marcarSegmento($('segPaleta'), 'data-paleta', p.palette);
    marcarSegmento($('segTam'), 'data-tam', p.numberSize);
    marcarSegmento($('segUnid'), 'data-unid', p.units);
    marcarSegmento($('segPrev'), 'data-prev', E.estadoPrev);
    ponerSwitch($('apContraste'), !!p.highContrast);
    $('apAuto').hidden = p.appearanceMode !== 'auto';
    texto('apAutoTxt', (E.plat.sdk || 0) >= 29 ?
      'Este equipo (Android 10 o superior) sigue el modo oscuro del sistema. Estas horas se usan solo si el sistema no lo informa.' :
      'Este equipo no informa el modo del sistema: se usa el modo claro entre estas horas.');
    if (p.palette !== 'personalizada') $('apPers').innerHTML = '';
    else if (!conservarEditor) pintarEditorPaleta();
    else actualizarAvisosPaleta();
    $('apCodigo').value = GVL.exportarTema(p);
    // Vista previa del rango elegido
    var mp = MUESTRA_PREVIA[E.estadoPrev] || MUESTRA_PREVIA.ok, viejo = E.estadoPrev === 'viejo';
    texto('prevValor', txtValor(mp[0]));
    $('prevFlecha').innerHTML = viejo ? '' : svgFlecha(mp[1]);
    texto('prevSub', GVL.nombreUnidad(unidad()) + (viejo ? ' · sin datos recientes' : ' · ' + ['bajando', 'bajando lento', 'estable', 'subiendo lento', 'subiendo'][mp[1] + 2]));
    texto('prevRango', viejo ? 'SIN DATOS' : NOMBRES_RANGO[E.estadoPrev]);
    ponerIcono($('prevIco'), E.estadoPrev);
    clase(document.querySelector('.vista-previa'), 'previa-viejo', viejo);
    marcarSegmento($('segVfTam'), 'data-vft', p.floatSize);
    marcarSegmento($('segVfPos'), 'data-vfp', p.floatPos);
    $('btnVfProbar').hidden = E.plat.platform !== 'android';
    ponerDeslizador('apVfOpac', GVL.opacidadVentana(p.floatOpacity));
    atenuacionDeVelador(p);
    aplicarNoche();
    aplicarClasesCuerpo();
    render();
    pintarVentanaPrevia();
  }

  /** Pantalla del equipo en dp (para la vista previa a escala). */
  function pantallaDp() {
    var p = E.plat, d = p.density || 1;
    if (p.screenW && p.screenH) return { w: p.screenW / d, h: p.screenH / d, d: d };
    return p.isTv === false ? { w: 412, h: 915, d: 1 } : { w: 960, h: 540, d: 1 };
  }

  function textoDespl(v, auto) {
    return (v / 10).toFixed(1).replace('.', ',') + ' %' + (auto ? ' · zona segura' : '');
  }

  /** Deslizadores de distancia al borde (milésimas; -1 = automático: zona segura). */
  function ponerDesplazamientos() {
    var p = E.apPrev, au = GVL.desplAuto(E.plat.isTv !== false, p.floatPos), cen = /cen$/.test(p.floatPos);
    var dx = p.floatDx == null || p.floatDx < 0 ? au.x : p.floatDx, dy = p.floatDy == null || p.floatDy < 0 ? au.y : p.floatDy;
    ponerDeslizador('apVfDx', dx);
    ponerDeslizador('apVfDy', dy);
    texto('vVfDx', cen ? 'centrada' : textoDespl(dx, !(p.floatDx >= 0)));
    texto('vVfDy', textoDespl(dy, !(p.floatDy >= 0)));
    $('apVfDx').disabled = cen;
    texto('tVfDx', 'Distancia al borde ' + (/izq$/.test(p.floatPos) ? 'izquierdo' : (cen ? 'lateral' : 'derecho')));
    texto('tVfDy', 'Distancia al borde ' + (p.floatPos.indexOf('ab') === 0 ? 'inferior' : 'superior'));
    $('btnVfAuto').disabled = !(p.floatDx >= 0 || p.floatDy >= 0);
  }

  /**
   * Vista previa de la ventana flotante: la pantalla de este equipo a escala, con la ventana en su
   * posición exacta (misma lógica que VentanaFlotante.colocar: nunca sale de la pantalla).
   */
  var EST_PREVIA = { ub: 0, b: 1, ok: 2, a: 3, ua: 4, viejo: 5 };
  function pintarVentanaPrevia() {
    var cv = $('vfCanvas'), caja = $('vfPrevia'), p = E.apPrev;
    if (!cv || !p || !caja.parentNode.offsetWidth) return;
    var pd = pantallaDp(), disp = caja.parentNode.clientWidth;
    var anchoCaja = Math.min(disp, Math.round(pd.w >= pd.h ? disp : 220 * pd.w / pd.h));
    var esc = anchoCaja / pd.w, altoCaja = Math.round(pd.h * esc);
    if (altoCaja > 420) { esc = 420 / pd.h; altoCaja = 420; anchoCaja = Math.round(pd.w * esc); }
    caja.style.width = anchoCaja + 'px';
    caja.style.height = altoCaja + 'px';
    var est = E.estadoPrev && EST_PREVIA[E.estadoPrev] != null ? E.estadoPrev : 'ok', mp = MUESTRA_PREVIA[est];
    var dpr = window.devicePixelRatio || 1, idx = EST_PREVIA[est];
    var r = GVL.dibujarVentana(cv, { estado: idx, mg: mp[0], trend: mp[1], edad: idx === 5 ? 25 : 2, ap: p, oscuro: esOscuroAhora(), alerta: false, dp: dpr * esc });
    var w = r.w / dpr, h = r.h / dpr;
    cv.style.width = w + 'px';
    cv.style.height = h + 'px';
    // posición calculada en px reales de la pantalla y llevada a la escala de la caja
    var c = GVL.colocarVentana(Math.round(pd.w * pd.d), Math.round(pd.h * pd.d), Math.round(w / esc * pd.d), Math.round(h / esc * pd.d),
      pd.d, E.plat.isTv !== false, p.floatPos, p.floatDx, p.floatDy);
    cv.style.left = Math.round(c.l / pd.d * esc) + 'px';
    cv.style.top = Math.round(c.t / pd.d * esc) + 'px';
    cv.style.right = 'auto';
    cv.style.bottom = 'auto';
    $('vfOpacAyuda').hidden = !!p.highContrast || GVL.opacidadVentana(p.floatOpacity) >= 70;
    ponerDesplazamientos();
  }

  // «Probar en pantalla»: la ventana real unos 10 s; en TV las flechas la mueven y OK guarda.
  function probarVentana() {
    var ok = datos.probarVentana(E.apPrev);
    if (!ok) { cerrarTodo(); abrir('dlgPermiso', $('btnAbrirPermiso')); return; }
    E.pruebaVf = true;
    $('vfProbando').hidden = false;
    texto('vfProbando', E.plat.isTv !== false ? 'Probando en pantalla: las flechas mueven la ventana · OK guarda la posición · Atrás termina.'
      : 'Probando en pantalla durante 10 segundos.');
  }

  function finPruebaVentana() {
    E.pruebaVf = false;
    $('vfProbando').hidden = true;
  }

  /** Flechas durante la prueba: mueven 1 % desde el borde del ancla (recortado a 0–25 %). */
  function moverPrueba(dir) {
    var p = E.apPrev, au = GVL.desplAuto(E.plat.isTv !== false, p.floatPos);
    var dx = p.floatDx >= 0 ? p.floatDx : au.x, dy = p.floatDy >= 0 ? p.floatDy : au.y;
    var izq = /izq$/.test(p.floatPos), cen = /cen$/.test(p.floatPos), abajo = p.floatPos.indexOf('ab') === 0, paso = 10;
    if (!cen && (dir === 'izq' || dir === 'der')) dx += ((dir === 'der') === izq ? paso : -paso);
    if (dir === 'arr' || dir === 'aba') dy += ((dir === 'aba') !== abajo ? paso : -paso);
    p.floatDx = cen ? p.floatDx : Math.max(0, Math.min(250, dx));
    p.floatDy = Math.max(0, Math.min(250, dy));
    p.floatPosSet = true;
    pintarVentanaPrevia();
    datos.probarVentana(p);
  }

  function guardarPrueba() {
    var p = E.apPrev;
    var res = datos.guardarConfig({ floatPos: p.floatPos, floatDx: p.floatDx, floatDy: p.floatDy, floatSize: p.floatSize, floatOpacity: p.floatOpacity, floatPosSet: true });
    if (res && res.ok) E.config = res.config;
    datos.terminarPruebaVentana();
    finPruebaVentana();
    toast('Posición de la ventana flotante guardada');
  }

  /** Los 5 colores propios ya validados y normalizados uno por uno (nunca texto arbitrario). */
  function coloresPropios() {
    var lista = GVL.normalizarColores(E.apPrev.customColors);
    return lista || GVL.semillasDe({ palette: 'estandar' }).semillas.slice(0);
  }

  function avisoColor(cols, i) {
    var p = E.apPrev, oscuro = esOscuroAhora();
    var fondo = GVL.esquemaNeutro(estiloBase(p.style), oscuro, !!p.highContrast).bg;
    var r = GVL.contraste(cols[i], fondo), msgs = [];
    if (r < 3) msgs.push('Poco contraste con el fondo (' + r.toFixed(1).replace('.', ',') + ':1): GlucoVista ajusta el tono del texto y de las tarjetas para que se lea bien.');
    var claves = ['ub', 'b', 'ok', 'a', 'ua'];
    for (var j = 0; j < 5; j++) {
      if (j !== i && GVL.deltaE(cols[i], cols[j]) < 15) msgs.push('Se parece mucho a «' + NOMBRES_CORTOS[claves[j]] + '».');
    }
    return msgs.join(' ');
  }

  function pintarEditorPaleta() {
    var cols = coloresPropios(), claves = ['ub', 'b', 'ok', 'a', 'ua'], h = '';
    for (var i = 0; i < 5; i++) {
      h += '<div class="pers-fila"><div class="pers-cab"><span class="pers-nombre"><i class="pt" id="ptPers' + i + '" style="background-color:' + esc(cols[i]) + '"></i>' +
        NOMBRES_CORTOS[claves[i]] + '</span>' + campo('Código', '<input class="pers-hex" data-i="' + i + '" type="text" maxlength="7" spellcheck="false" value="' + esc(cols[i]) + '">') +
        '</div><div class="muestras">';
      for (var k = 0; k < GVL.MUESTRAS.length; k++) {
        var m = GVL.MUESTRAS[k];
        h += '<button type="button" class="muestra' + (m === cols[i].toUpperCase() ? ' on' : '') + '" data-i="' + i + '" data-color="' + m +
          '" style="background-color:' + m + '" aria-label="' + NOMBRES_CORTOS[claves[i]] + ': ' + m + '"></button>';
      }
      h += '</div><p class="aviso-color tenue" id="avisoPers' + i + '">' + esc(avisoColor(cols, i)) + '</p></div>';
    }
    $('apPers').innerHTML = h;
  }

  function actualizarAvisosPaleta() {
    var cols = coloresPropios();
    for (var i = 0; i < 5; i++) {
      var av = $('avisoPers' + i), pt = $('ptPers' + i);
      if (av) av.textContent = avisoColor(cols, i);
      if (pt) pt.style.backgroundColor = cols[i];
    }
    var ms = document.querySelectorAll('#apPers .muestra');
    for (var k = 0; k < ms.length; k++) clase(ms[k], 'on', ms[k].getAttribute('data-color') === cols[parseInt(ms[k].getAttribute('data-i'), 10)].toUpperCase());
  }

  function ponerColorPropio(i, color, conservarEditor) {
    var cols = coloresPropios();
    cols[i] = color.toUpperCase();
    E.apPrev.customColors = cols.join(',');
    refrescarApariencia(conservarEditor);
  }

  function aplicarPreset(i) {
    var t = GVL.PRESETS[i], a = t.ap;
    for (var k in a) if (a.hasOwnProperty(k) && k !== 'nightMode' && k !== 'nightLevel') E.apPrev[k] = a[k];
    if (!a.numberSize) E.apPrev.numberSize = 'auto';
    E.apExtra = a.nightMode ? { nightMode: a.nightMode, nightLevel: a.nightLevel } : null;
    // Otro tema después de Velador: se quita su atenuación permanente (un horario propio se respeta)
    if (!a.nightMode && cfg().nightMode === 'on') E.apExtra = { nightMode: 'off', nightLevel: num(cfg().nightLevel, 60) };
    refrescarApariencia(false);
    aplicarNoche();
    toast('Tema «' + t.nombre + '» en vista previa' + (a.nightMode === 'on' ? ': además atenúa la pantalla siempre (se cambia en Ajustes → Atenuar la pantalla)' : '') +
      '. Toca Guardar para conservarlo.', a.nightMode === 'on' ? 5000 : 2500);
  }

  function guardarApariencia() {
    var cambios = {}, p = E.apPrev;
    for (var i = 0; i < CAMPOS_AP.length; i++) cambios[CAMPOS_AP[i]] = p[CAMPOS_AP[i]];
    if (p.palette !== 'personalizada') delete cambios.customColors;
    if (p.floatPosSet) cambios.floatPosSet = true;
    if (E.pruebaVf) { datos.terminarPruebaVentana(); finPruebaVentana(); }
    if (E.apExtra) { cambios.nightMode = E.apExtra.nightMode; cambios.nightLevel = E.apExtra.nightLevel; }
    var res = datos.guardarConfig(cambios);
    if (!res || !res.ok) { mostrarResultado($('apResultado'), 'error', esc((res && res.error) || 'No se pudo guardar.')); return; }
    E.config = res.config;
    E.apPrev = null;
    E.apExtra = null;
    E.estadoPrev = null;
    // Desde Ajustes se vuelve a Ajustes; desde el menú, a la pantalla principal para ver el cambio
    if (E.pila.indexOf('dlgAjustes') >= 0) { cerrar(); ponerRangos(); } else cerrarTodo();
    aplicarClasesCuerpo();
    aplicarNoche();
    render();
    var n = nocheEfectiva();
    toast(n.activo ? 'Apariencia guardada. La pantalla sigue atenuada al ' + n.nivel + ' %: se quita en Ajustes → Atenuar la pantalla' : 'Apariencia guardada', n.activo ? 5000 : 2500);
  }

  function copiarCodigo() {
    var inp = $('apCodigo');
    inp.focus();
    inp.select();
    var ok = false;
    try { ok = document.execCommand('copy'); } catch (e) { ok = false; }
    toast(ok ? 'Código copiado' : 'Código seleccionado: anótalo o cópialo manteniéndolo presionado', 3000);
  }

  function aplicarCodigo() {
    var r = GVL.importarTema($('impCodigo').value);
    if (!r.ok) { mostrarResultado($('impResultado'), 'error', esc(r.error)); return; }
    for (var k in r.apariencia) if (r.apariencia.hasOwnProperty(k)) E.apPrev[k] = r.apariencia[k];
    cerrar();
    refrescarApariencia(false);
    toast('Tema importado en vista previa. Toca Guardar para conservarlo.', 3000);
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
      if (E.polling && !antes) { pedir(false); programarSondeo(); buscarActAuto(); }
    },
    nativeEvent: function (n) {
      if (String(n).indexOf('upd-') === 0) { eventoAct(n, arguments[1], arguments[2], arguments[3]); return; }
      if (n === 'pip-cerrada') { E.plat = datos.plataforma() || E.plat; ofrecerSinMiniatura(); return; }
      if (n === 'prueba-fin') { finPruebaVentana(); return; }
      if (n === 'sonido-sistema') {
        var nombre = arguments.length > 1 ? arguments[1] : null;
        if (nombre) { E.config.hasSystemSound = true; texto('alSistemaSub', 'Elegido: ' + nombre); toast('Sonido del sistema: ' + nombre); }
        return;
      }
      if (n === 'modo-sistema') { E.sistemaOscuro = arguments.length > 1 ? arguments[1] : null; aplicarClasesCuerpo(); return; }
      if (n === 'overlay-permiso') { cerrarTodo(); abrir('dlgPermiso', $('btnAbrirPermiso')); }
      else if (n === 'notif-denegada') { E.plat.notifEnabled = false; E.plat.notifDenied = true; toast('Sin permiso de notificaciones: la notificación con la glucosa queda desactivada. Puedes activarla después en el menú.', 6000); }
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
    on($('btnNotifSi'), 'click', function () { cerrar(); datos.primerUsoTerminado(true); });
    on($('chipAct'), 'click', function (e) { e.stopPropagation(); abrirActualizaciones(false); });
    on($('btnBuscarAct'), 'click', function () { abrirActualizaciones(true); });
    on($('btnActBuscar'), 'click', buscarActManual);
    on($('btnActInstalar'), 'click', descargarAct);
    on($('btnActCancelar'), 'click', function () { datos.cancelarActualizacion(); texto('actProgTxt', 'Cancelando…'); });
    on($('btnActPermiso'), 'click', function () { if (!datos.abrirPermisoInstalar()) { E.act.sinAjuste = true; pintarAct(); } });
    on($('segAct'), 'click', function (e) {
      var b = ancestro(e.target, 'data-act');
      if (!b) return;
      E.ajAct = b.getAttribute('data-act');
      marcarSegmento($('segAct'), 'data-act', E.ajAct);
      texto('ajActSub', textoAjAct());
    });
    on($('btnMiniNo'), 'click', function () { responderMiniatura(true); });
    on($('btnMiniSeguir'), 'click', function () { responderMiniatura(false); });
    on($('btnNotifNo'), 'click', function () {
      cerrar();
      datos.notificacion(false);      // decidido: queda desactivada y no se vuelve a ofrecer sola
      toast('Puedes activar la notificación con la glucosa cuando quieras desde el menú.', 5000);
    });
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
    var sws = ['ajBurn', 'ajAutoMini', 'ajBoot', 'ajNocheSw'];
    for (var i = 0; i < sws.length; i++) {
      on($(sws[i]), 'click', function () { ponerSwitch(this, !leerSwitch(this)); refrescarNocheVisible(); });
    }
    var desl = document.querySelectorAll('.deslizador');
    for (i = 0; i < desl.length; i++) {
      on(desl[i], 'input', function () { actualizarDeslizador(this); });
      on(desl[i], 'change', function () { actualizarDeslizador(this); });
    }
    on($('btnGuardar'), 'click', guardarAjustes);
    on($('btnOlvidar'), 'click', olvidarCuenta);
    var camposUrl = [$('ajCampos'), $('asisCampos')];
    for (var cu = 0; cu < camposUrl.length; cu++) {
      on(camposUrl[cu], 'input', function (e) {
        var t = e.target || e.srcElement;
        if (t && t.getAttribute && t.getAttribute('data-k') === 'nsUrl') revisarHttp(t);
      });
    }
    on($('ajAlertas'), 'click', abrirAlertas);
    on($('btnEntendido'), 'click', function (e) { e.stopPropagation(); entendido(); });
    on($('btnSil30'), 'click', function (e) { e.stopPropagation(); silenciar(30); });
    on($('btnSil15'), 'click', function (e) { e.stopPropagation(); silenciar(15); });
    on($('btnSil60'), 'click', function (e) { e.stopPropagation(); silenciar(60); });
    on($('btnReanudar'), 'click', function (e) { e.stopPropagation(); datos.reanudarAlertas(); actualizarAlerta(); toast('Alertas reanudadas', 2000); });
    on($('alTipos'), 'click', function (e) {
      var sw = ancestro(e.target, 'data-al');
      if (sw) {
        ponerSwitch(sw, !leerSwitch(sw));
        $('alOp-' + sw.getAttribute('data-al')).hidden = !leerSwitch(sw);
        return;
      }
      var pr = ancestro(e.target, 'data-al-probar');
      if (pr) {
        var k = pr.getAttribute('data-al-probar');
        datos.probarSonido(document.querySelector('[data-al-son="' + k + '"]').value, num($('alVol').value, 80));
      }
    });
    on($('alQuiet'), 'click', function () { ponerSwitch(this, !leerSwitch(this)); $('alQuietHoras').hidden = !leerSwitch(this); });
    on($('alPantalla'), 'click', function () { ponerSwitch(this, !leerSwitch(this)); });
    on($('alElegir'), 'click', function () { datos.elegirSonidoSistema(); });
    on($('btnGuardarAl'), 'click', guardarAlertas);
    on($('btnIrAjustes'), 'click', function () { cerrar(); abrirAjustes(); });
    on($('ajApariencia'), 'click', abrirApariencia);
    function segmento(id, attr, fn) {
      on($(id), 'click', function (e) { var b = ancestro(e.target, attr); if (b) fn(b.getAttribute(attr)); });
    }
    segmento('segModo', 'data-modo', function (v) { E.apPrev.appearanceMode = v; refrescarApariencia(true); });
    segmento('segEstilo', 'data-estilo', function (v) { E.apPrev.style = v; refrescarApariencia(true); });
    segmento('segPaleta', 'data-paleta', function (v) { E.apPrev.palette = v; refrescarApariencia(false); });
    segmento('segTam', 'data-tam', function (v) { E.apPrev.numberSize = v; refrescarApariencia(true); });
    segmento('segUnid', 'data-unid', function (v) { E.apPrev.units = v; refrescarApariencia(true); });
    segmento('segPrev', 'data-prev', function (v) { E.estadoPrev = v; refrescarApariencia(true); });
    segmento('segVfTam', 'data-vft', function (v) { E.apPrev.floatSize = v; refrescarApariencia(true); });
    segmento('segVfPos', 'data-vfp', function (v) {
      var p = E.apPrev;
      if (p.floatPos.indexOf('ab') !== v.indexOf('ab') && p.floatDy < 0) p.floatDy = -1;   // la zona segura cambia arriba/abajo
      p.floatPos = v;
      p.floatPosSet = true;
      refrescarApariencia(true);
      if (E.pruebaVf) datos.probarVentana(p);
    });
    on($('apVfDx'), 'input', function () { if (!E.apPrev) return; E.apPrev.floatDx = parseInt(this.value, 10); E.apPrev.floatPosSet = true; pintarVentanaPrevia(); if (E.pruebaVf) datos.probarVentana(E.apPrev); });
    on($('apVfDy'), 'input', function () { if (!E.apPrev) return; E.apPrev.floatDy = parseInt(this.value, 10); E.apPrev.floatPosSet = true; pintarVentanaPrevia(); if (E.pruebaVf) datos.probarVentana(E.apPrev); });
    on($('btnVfAuto'), 'click', function () { E.apPrev.floatDx = -1; E.apPrev.floatDy = -1; pintarVentanaPrevia(); if (E.pruebaVf) datos.probarVentana(E.apPrev); });
    on($('btnVfProbar'), 'click', probarVentana);
    on($('apVfOpac'), 'input', function () {
      if (!E.apPrev) return;
      E.apPrev.floatOpacity = GVL.opacidadVentana(this.value);
      pintarVentanaPrevia();
    });
    segmento('presets', 'data-preset', function (v) { aplicarPreset(parseInt(v, 10)); });
    on($('apContraste'), 'click', function () { E.apPrev.highContrast = !E.apPrev.highContrast; refrescarApariencia(true); });
    on($('apDesde'), 'change', function () { E.apPrev.lightFrom = this.value; refrescarApariencia(true); });
    on($('apHasta'), 'change', function () { E.apPrev.lightTo = this.value; refrescarApariencia(true); });
    on($('apPers'), 'click', function (e) {
      var b = ancestro(e.target, 'data-color');
      if (!b) return;
      var i = parseInt(b.getAttribute('data-i'), 10), col = b.getAttribute('data-color');
      ponerColorPropio(i, col, false);
      enfocar(document.querySelector('#apPers .muestra[data-i="' + i + '"][data-color="' + col + '"]'));
    });
    on($('apPers'), 'input', function (e) {
      var t = e.target;
      if (!t.getAttribute || t.getAttribute('data-i') == null) return;
      var v = t.value.replace(/\s+/g, '');
      if (v.charAt(0) !== '#') v = '#' + v;
      if (/^#[0-9a-fA-F]{6}$/.test(v)) ponerColorPropio(parseInt(t.getAttribute('data-i'), 10), v, true);
    });
    on($('btnGuardarAp'), 'click', guardarApariencia);
    on($('btnQuitarAtenuar'), 'click', quitarAtenuacion);
    on($('btnCopiar'), 'click', copiarCodigo);
    on($('btnImportar'), 'click', function () { $('impCodigo').value = ''; $('impResultado').hidden = true; abrir('dlgImportar', $('impCodigo')); });
    on($('btnAplicarCod'), 'click', aplicarCodigo);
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
    if (E.pruebaVf && arriba() === 'dlgApariencia') {          // prueba en pantalla: mover / guardar / terminar
      if (dir) { e.preventDefault(); moverPrueba(dir); return; }
      if (kc === 13 || kc === 23) { e.preventDefault(); guardarPrueba(); return; }
      if (kc === 27 || kc === 4 || kc === 8) { e.preventDefault(); datos.terminarPruebaVentana(); finPruebaVentana(); return; }
    }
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
    buscarActAuto();
  }

  // ---------------------------------------------------------------------------
  // Actualizaciones (GitHub Releases; la decisión y la verificación son nativas)
  // ---------------------------------------------------------------------------
  /** Búsqueda automática: el nativo decide si toca (máx. 1 vez al día). En silencio salvo versión nueva. */
  function buscarActAuto() {
    if (!cfg().configured || E.plat.platform !== 'android' || !datos.buscarActualizacion) return;
    datos.buscarActualizacion(false, function (r) {
      if (r && r.estado === 'nueva' && r.info) { E.act.info = r.info; E.act.estado = 'nueva'; E.act.mensaje = r.mensaje; }
      pintarChipAct();
    });
  }

  /** Aviso discreto y enfocable en la pantalla principal; nunca durante una alerta de glucosa. */
  function pintarChipAct() {
    var chip = $('chipAct'), info = E.act.info;
    var hayAlerta = !$('alerta').hidden;
    chip.hidden = !info || hayAlerta;
    if (info) texto('chipActTxt', 'Versión ' + info.versionName + ' disponible');
  }

  function textoActMenu() {
    if (E.act.info) return 'Versión ' + E.act.info.versionName + ' disponible';
    return E.plat.updateMode === 'manual' ? 'Solo manual: búscalas cuando quieras' : 'Se buscan solas una vez al día';
  }

  function abrirActualizaciones(buscar) {
    E.plat = datos.plataforma() || {};
    var st = datos.estadoActualizacion() || {};
    if (st.estado === 'nueva' && st.info) { E.act.info = st.info; E.act.estado = 'nueva'; E.act.mensaje = st.mensaje; }
    E.act.descargando = !!st.descargando;
    E.act.permiso = false;
    texto('actVersion', 'Versión instalada: ' + VERSION);
    pintarAct();
    abrir('dlgAct', E.act.info ? $('btnActInstalar') : $('btnActBuscar'));
    if (buscar) buscarActManual();
  }

  function buscarActManual() {
    E.act.estado = 'buscando';
    E.act.mensaje = 'Buscando actualizaciones…';
    pintarAct();
    datos.buscarActualizacion(true, function (r) {
      r = r || {};
      E.act.estado = r.estado || 'error';
      E.act.mensaje = r.mensaje || 'No se pudo consultar las actualizaciones. Se volverá a intentar más tarde.';
      E.act.info = r.estado === 'nueva' && r.info ? r.info : null;
      pintarAct();
      pintarChipAct();
      enfocar(E.act.info ? $('btnActInstalar') : $('btnActBuscar'));
    });
  }

  function mb(b) { return (b / 1048576).toFixed(1).replace('.', ',') + ' MB'; }

  function pintarAct() {
    var a = E.act, info = a.info;
    texto('actEstado', a.mensaje || (info ? 'Versión ' + info.versionName + ' disponible.' : 'Pulsa «Buscar actualizaciones» para consultar.'));
    var notas = $('actNotas');
    notas.hidden = !info || !info.notas;
    if (info && info.notas) notas.textContent = info.notas + (info.size ? '\n\nDescarga: ' + mb(info.size) : '');
    $('actProg').hidden = !a.descargando;
    $('btnActInstalar').hidden = !info || a.descargando || a.permiso;
    texto('btnActInstalar', a.permiso ? 'Instalar' : 'Descargar e instalar');
    $('btnActCancelar').hidden = !a.descargando;
    $('btnActBuscar').hidden = a.descargando || a.estado === 'buscando' || !!info;
    $('actPermiso').hidden = !a.permiso;
    $('btnActPermiso').hidden = !a.permiso;
    if (a.permiso) $('btnActInstalar').hidden = false;
    $('actAdb').hidden = !(a.permisoTv || !E.plat.sdk || E.plat.sdk < 26 || a.sinAjuste);
  }

  function descargarAct() {
    if (E.act.permiso) { E.act.mensaje = 'Instalando…'; datos.instalarActualizacion(); pintarAct(); return; }
    E.act.descargando = true;
    E.act.mensaje = 'Descargando ' + (E.act.info ? 'la versión ' + E.act.info.versionName : 'la actualización') + '…';
    progresoAct(0, 0, E.act.info ? E.act.info.size : 0);
    pintarAct();
    enfocar($('btnActCancelar'));
    datos.descargarActualizacion();
  }

  function progresoAct(pct, bytes, total) {
    $('actBarra').style.backgroundSize = Math.max(0, Math.min(100, pct)) + '% 100%';
    texto('actProgTxt', (pct >= 0 ? pct + ' %' : '') + (total ? ' · ' + mb(bytes) + ' de ' + mb(total) : ''));
  }

  function eventoAct(n, a1, a2, a3) {
    var A = E.act;
    if (n === 'upd-progreso') { A.descargando = true; progresoAct(a1, a2, a3); return; }
    if (n === 'upd-verificada') { A.descargando = false; A.mensaje = 'Descarga verificada (SHA-256, firma y versión). Instalando…'; }
    else if (n === 'upd-error') { A.descargando = false; A.permiso = false; A.mensaje = a1 || 'No se pudo completar la actualización.'; }
    else if (n === 'upd-permiso') { A.descargando = false; A.permiso = true; A.permisoTv = !!a1; A.mensaje = 'Falta un permiso para instalar.'; }
    else if (n === 'upd-instalacion') {
      A.descargando = false;
      if (a1 === 'iniciada') { A.permiso = false; A.mensaje = 'Instalando… Si Android lo pide, confirma la actualización en su pantalla.'; }
      else if (a1 === 'confirmar') A.mensaje = 'Confirma la actualización en la pantalla de Android.';
      else if (a1 === 'ok') A.mensaje = 'Actualización instalada. GlucoVista se reinicia con la versión nueva.';
      else A.mensaje = a2 || 'No se pudo instalar la actualización.';
    }
    if (arriba() === 'dlgAct') { pintarAct(); enfocar(enfocables($('dlgAct')).pop()); }
    else if (n === 'upd-error' || (n === 'upd-instalacion' && a1 === 'error')) toast(A.mensaje, 6000);
  }


  function iniciar() {
    ajustarEscala();
    enlazar();
    texto('reloj', horaTxt(new Date()));
    var d = new Date();
    setTimeout(cadaMinuto, (60 - d.getSeconds()) * 1000 - d.getMilliseconds() + 30);
    E.plat = datos.plataforma() || {};
    E.sistemaOscuro = E.plat.systemDark === true || E.plat.systemDark === false ? E.plat.systemDark : null;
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
    else {
      empezar();
      actualizarAlerta();
      if (E.plat.secretsLost || cfg().secretLost) abrir('dlgClave', $('btnIrAjustes'));
      else if (E.plat.pipCerrada) ofrecerSinMiniatura();
      avisarMiniApagada();
    }
  }

  iniciar();
})();
