/*
 * GlucoVista 2.1 — lógica de la interfaz (ES5: funciona en el WebView de Android 5.0, Chromium 37).
 * Todo acceso a datos/configuración pasa por `datos` (datos.js).
 * Expone window.GV para el código nativo: back(), openMenu(), setCompact(b), setPolling(b), nativeEvent(n).
 * Temporizadores: datos 1 vez por minuto, reloj 1 vez por minuto (alineado al cambio de minuto)
 * y uno puntual para el momento exacto en que la lectura pasa a «vieja». Nada corre en bucle.
 */
(function () {
  'use strict';

  var VERSION = '2.6.0';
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
    ['sindatos', 'Sin datos', 'No llegan lecturas durante un rato (red, sensor o servicio caído). Activada por defecto: conviene dejarla encendida.'],
    ['caida', 'Caída rápida', 'La tendencia es «bajando» o «bajando muy rápido».']
  ];
  var SONIDOS = [['insistente', 'Insistente'], ['suave', 'Suave'], ['campana', 'Campana'], ['caida', 'Descendente'], ['aviso', 'Aviso corto'], ['sistema', 'Sonido del sistema']];
  var REPETIR = [[5, 'Cada 5 min'], [10, 'Cada 10 min'], [15, 'Cada 15 min'], [30, 'Cada 30 min'], [45, 'Cada 45 min'], [60, 'Cada 60 min'], [120, 'Cada 2 h']];
  var PLAZOS = [[10, 'Tras 10 min'], [15, 'Tras 15 min'], [20, 'Tras 20 min'], [30, 'Tras 30 min'], [45, 'Tras 45 min'], [60, 'Tras 60 min']];
  var CAMPOS_AP = ['appearanceMode', 'lightFrom', 'lightTo', 'style', 'palette', 'customColors', 'highContrast', 'numberSize', 'units',
    'floatSize', 'floatOpacity', 'floatPos', 'floatDx', 'floatDy'];
  var AP_DEFECTO = { appearanceMode: 'oscuro', lightFrom: '07:00', lightTo: '20:00', style: 'brisa', palette: 'estandar',
    customColors: '#FF4D6A,#FF9F45,#3DDC97,#FFD84D,#C48BFF', highContrast: false, numberSize: 'auto', units: 'mgdl',
    floatSize: 'mediano', floatOpacity: 72, floatPos: 'ar-izq', floatDx: -1, floatDy: -1 };
  /** Estilos: Material o iPhone como base de colores; los diseños (2.5) se dibujan sobre Material. */
  var NOMBRES_ESTILO = { material: 'Material', ios: 'iPhone', aurora: 'Aurora', instrumento: 'Instrumento', capas: 'Capas', curva: 'Curva', brisa: 'Brisa' };
  var DISENOS = { aurora: 1, instrumento: 1, capas: 1, curva: 1, brisa: 1 };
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
    return GVL.esOscuro(a.appearanceMode, sdkTema(), E.sistemaOscuro, d.getHours() * 60 + d.getMinutes(), a.lightFrom, a.lightTo);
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

  /**
   * Diseños en los diálogos y las vistas (menú, Ajustes, día, noche…): la misma firma que la pantalla
   * principal (degradado de Brisa, resplandor de Aurora, paneles de Capas…) con el color del rango actual.
   * Se genera aquí porque depende del color del rango, que cambia con cada lectura.
   */
  function aplicarCssDiseno(a, oscuro, ac, est) {
    var d = DISENOS[a.style] && !ac ? a.style : '';
    var acc = colRango(est, oscuro, ac);
    var clave = d + acc + oscuro;
    if (E.cssDisenoClave === clave) return;
    E.cssDisenoClave = clave;
    var el = $('cssDiseno');
    if (!el) {
      el = document.createElement('style');
      el.id = 'cssDiseno';
      document.getElementsByTagName('head')[0].appendChild(el);
    }
    var D = 'html body.d-' + d + ' ', css = '';
    var dlg = D + '.dialogo', sec = [D + '.dialogo .seccion', D + '.pv .v-card', D + '.pv .v-tile', D + '.pv .v-panel', D + '.pv .s-card', D + '.pv .n-ev', D + '.pv .f-card'].join(',');
    var vidrio = oscuro ? 'background-color:rgba(255,255,255,.05);border:1px solid rgba(255,255,255,.09);' :
      'background-color:rgba(255,255,255,.62);border:1px solid rgba(255,255,255,.9);';
    if (d === 'brisa') {
      css += dlg + '{background-image:linear-gradient(165deg,' + rgba(acc, oscuro ? .2 : .16) + ' 0%,' + rgba(acc, 0) + ' 55%),linear-gradient(20deg,rgba(90,170,200,' + (oscuro ? .1 : .12) + ') 0%,rgba(90,170,200,0) 50%)}' +
        sec + '{' + vidrio + 'border-radius:22px}';
    } else if (d === 'aurora') {
      css += dlg + '{background-image:radial-gradient(ellipse farthest-side at 50% 0%,' + rgba(acc, oscuro ? .26 : .18) + ' 0%,' + rgba(acc, 0) + ' 100%)}' +
        sec + '{' + vidrio + '}';
    } else if (d === 'capas') {
      css += dlg + '{background-image:linear-gradient(135deg,' + rgba(acc, oscuro ? .32 : .22) + ' 0%,' + rgba(acc, 0) + ' 58%),linear-gradient(315deg,rgba(64,86,210,' + (oscuro ? .32 : .18) + ') 0%,rgba(64,86,210,0) 62%)}' +
        sec + '{' + (oscuro ? 'background-color:rgba(255,255,255,.1);border:1px solid rgba(255,255,255,.2);' : 'background-color:rgba(255,255,255,.62);border:1px solid rgba(255,255,255,.85);') + 'border-radius:24px}';
    } else if (d === 'curva') {
      css += dlg + '{background-image:linear-gradient(0deg,' + rgba(acc, oscuro ? .16 : .12) + ' 0%,' + rgba(acc, 0) + ' 38%)}' +
        sec + '{' + vidrio + '}';
    } else if (d === 'instrumento') {
      css += dlg + '{border:1px solid ' + rgba(acc, .35) + '}' +
        sec + '{' + (oscuro ? 'background-color:rgba(255,255,255,.035);border:1px solid rgba(255,255,255,.07);' : 'background-color:rgba(255,255,255,.55);border:1px solid rgba(0,0,0,.07);') + '}' +
        D + '.dialogo .seccion-tit, ' + D + '.pv .v-h2{text-transform:uppercase;letter-spacing:.12em;font-size:.8rem}';
    }
    el.textContent = css;
  }
  /** Color «fijo» del rango (el de los números) para el modo actual; gris neutro sin rango. */
  function colRango(k, oscuro, ac) {
    var i = GVL.ESTADOS.indexOf(k), a = ap(), s = GVL.semillasDe(a);
    return GVL.esquemaAcento(i < 0 ? GVL.NEUTRA : s.semillas[i], i < 0 ? 6 : s.croma, oscuro, ac).fijo;
  }

  function aplicarClasesCuerpo() {
    var a = ap(), oscuro = esOscuroAhora(), ac = !!a.highContrast;
    var estilo = estiloBase(a.style), cod = codigoPaleta(a);
    asegurarCssPersonalizado(a, oscuro, ac);
    var est = E.estadoPrev || E.tema;
    aplicarCssDiseno(a, oscuro, ac, est);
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
    if (E.conTiles) c.push('con-tiles');
    var pl = E.plat || {}, conf = !!cfg().configured;
    if (conf) c.push('configurado');
    if (pl.isTv !== true) c.push('tactil');                            // teléfono: gestos y lámpara
    else if (conf && !compacto) c.push('con-pestanas');               // TV: pestañas abajo
    else if ($('pestanas') && !$('pestanas').hidden) cerrarPestanas();
    var nueva = c.join(' ');
    if (cuerpo.className !== nueva) {
      var antes = cuerpo.className.match(/\bd-\w+/), despues = nueva.match(/\bd-\w+/);
      cuerpo.className = nueva;
      // Brisa: el número va del color del rango sobre el fondo claro (sin tarjeta de color detrás)
      $('lectura').className = 'lectura' + (despues && despues[0] === 'd-brisa' ? ' acento' : '');
      if (String(antes) !== String(despues) || (antes && nueva.indexOf('compacto') >= 0)) ajustarValor();   // el diseño cambia el espacio del número
      if (String(antes) !== String(despues) && E.lectura) pintarSpark(E.lectura, cfg(), ahora());   // Brisa agrega capas al gráfico
      if (String(antes) !== String(despues) && E.estiloVisto && !sinMovimiento()) {   // otro diseño: fundido cruzado de la pantalla
        var vi = $('vista');
        vi.className = 'vista';
        void vi.offsetWidth;
        vi.className = 'vista vista-cambia';
      }
      E.estiloVisto = true;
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
    escalarVistas();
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
    if (cruzarValor.activo) cruzarValor.remedir = true;   // la copia y la ampliación inflan la medida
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

  /** Cambia las horas del gráfico (detalle y pantalla principal) y las guarda. */
  function elegirHoras(h) {
    E.horas = h;
    datos.guardarPrefLocal('horasGrafico', h);
    if (E.lectura) pintarSpark(E.lectura, cfg(), ahora());
  }

  /** Horas del gráfico elegidas en el detalle (3, 6 o 12): se guardan y las usa también la pantalla principal. */
  function horasGuardadas() {
    var h = parseInt(datos.prefLocal('horasGrafico'), 10);
    return h === 3 || h === 6 || h === 12 ? h : 3;
  }

  /** Curva: las últimas horas elegidas como fondo de la tarjeta principal (área y línea del color del rango). */
  function pintarCurvaFondo(pts, c, t) {
    if (pts.length < 2) { $('curvaFondo').innerHTML = ''; return; }
    var H = E.horas * 3600, t0 = t - H, maxV = 300, i;
    for (i = 0; i < pts.length; i++) if (pts[i].v + 20 > maxV) maxV = Math.min(450, pts[i].v + 20);
    function X(tt) { return ((tt - t0) / H) * 300; }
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
    var H = E.horas * 3600;
    texto('sparkTit', 'Últimas ' + E.horas + ' horas');
    var sh = $('segSpark').getElementsByTagName('button');
    for (var k = 0; k < sh.length; k++) {
      var sel = sh[k].getAttribute('data-sh') === String(E.horas);
      clase(sh[k], 'on', sel);
      sh[k].setAttribute('aria-pressed', sel ? 'true' : 'false');
    }
    for (var i = 0; i < hist.length; i++) if (hist[i].t >= t - H && hist[i].t <= t + 600) pts.push(hist[i]);
    pintarCurvaFondo(pts, c, t);
    if (pts.length < 2) { $('spark').innerHTML = ''; return; }
    var t0 = t - H, maxV = 300;
    for (i = 0; i < pts.length; i++) if (pts[i].v + 20 > maxV) maxV = Math.min(450, pts[i].v + 20);
    function X(tt) { return ((tt - t0) / H) * 300; }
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
    $('spark').innerHTML = h + '</svg>' + (cuerpo.className.indexOf('d-brisa') >= 0 ? extrasBrisa(pts, c, t0, X, Y) : '');
  }

  /**
   * Brisa: zonas fuera de rango achuradas, límites punteados con su valor, halo bajo la línea,
   * punto en la última lectura y horas abajo. Va en HTML (porcentajes) para que el SVG estirado
   * (preserveAspectRatio="none") no deforme el texto, el punto ni el achurado.
   */
  function extrasBrisa(pts, c, t0, X, Y) {
    var yA = Y(c.high), yB = Y(c.low), u = pts[pts.length - 1], i;
    var h = '<div class="b-zona" style="top:0;height:' + yA.toFixed(1) + '%"></div>' +
      '<div class="b-zona" style="top:' + yB.toFixed(1) + '%;bottom:0"></div>' +
      '<div class="b-lim" style="top:' + yA.toFixed(1) + '%"><span>' + txtValor(c.high) + '</span></div>' +
      '<div class="b-lim" style="top:' + yB.toFixed(1) + '%"><span>' + txtValor(c.low) + '</span></div>' +
      '<svg class="b-halo" viewBox="0 0 300 100" preserveAspectRatio="none">';
    var tramo = [], prev = null;
    for (i = 0; i < pts.length; i++) {
      if (prev && pts[i].t - prev.t > 25 * 60) { if (tramo.length > 1) h += '<polyline class="acento" vector-effect="non-scaling-stroke" points="' + tramo.join(' ') + '"/>'; tramo = []; }
      tramo.push(X(pts[i].t).toFixed(1) + ',' + Y(pts[i].v).toFixed(1));
      prev = pts[i];
    }
    if (tramo.length > 1) h += '<polyline class="acento" vector-effect="non-scaling-stroke" points="' + tramo.join(' ') + '"/>';
    h += '</svg><i class="b-punto acento" style="left:' + (X(u.t) / 3).toFixed(1) + '%;top:' + Y(u.v).toFixed(1) + '%"></i><div class="b-horas">';
    var paso = E.horas <= 3 ? 1 : (E.horas <= 6 ? 2 : 3);   // una etiqueta cada 1, 2 o 3 horas
    var d = new Date(t0 * 1000);
    d.setMinutes(60, 0, 0);   // primera hora en punto dentro de la ventana
    while (d.getHours() % paso) d = new Date(d.getTime() + 3600000);
    for (; d.getTime() / 1000 < t0 + E.horas * 3600 - 600; d = new Date(d.getTime() + paso * 3600000)) {
      var p = X(d.getTime() / 1000) / 3;   // cerca de un borde se alinea hacia adentro para no salirse de la tarjeta
      h += '<span' + (p < 9 ? ' class="b-ini"' : p > 91 ? ' class="b-fin"' : '') + ' style="left:' + p.toFixed(1) + '%">' + horaTxt(d) + '</span>';
    }
    return h + '</div>';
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

    var cruce = cruzarValor(txtValor(r && r.mgdl != null ? r.mgdl : null));
    texto('unidad', GVL.nombreUnidad(unidad()));
    ponerIcono($('rangoIco'), estado);
    $('flecha').innerHTML = normal ? svgFlecha(r.trend) : '';
    texto('tendTxt', normal && r.trend != null && r.trendText ? ' · ' + r.trendText : '');
    var dTxt = normal ? textoDelta(deltaDe(r)) : '';
    texto('delta', dTxt);
    texto('deltaNum', dTxt.replace(' · ', ''));   // Brisa: el delta bajo la flecha
    pintarDatos(r, t);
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
    pintarAvatarPrincipal(c.patientName || (r && r.patient) || '');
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
    if (cruce) cruce();
    programarCambioAViejo();
    pintarVelador();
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
    if (E.lectura) render(); else pintarVelador();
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
  /** Marca en <html> si hay una alerta en pantalla (el cuerpo lo reescribe aplicarClasesCuerpo). */
  function marcarAlerta(si) {
    var h = document.documentElement, c = h.className.replace(/(^|\s)con-alerta(?=\s|$)/g, '').replace(/^\s+|\s+$/g, '');
    h.className = si ? (c ? c + ' ' : '') + 'con-alerta' : c;
  }

  function actualizarAlerta() {
    var st = datos.estadoAlertas() || {}, caja = $('alerta');
    E.alerta = st;
    marcarAlerta(!!st.activa);
    pintarVelador();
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

  /**
   * Abre un diálogo. En horizontal crece desde lo que lo abrió (`origen`, o el elemento con foco):
   * transformación de contenedor. En vertical sube como hoja inferior (animación de CSS).
   */
  function abrir(id, primero, origen) {
    var desde = rectVisible(origen || document.activeElement);
    var sinVelo = $('capa').hidden;
    $('capa').hidden = false;
    if (sinVelo) { $('capa').className = 'capa'; void $('capa').offsetWidth; $('capa').className = 'capa capa-entra'; }
    if (E.pila.length) $(E.pila[E.pila.length - 1]).hidden = true;
    E.focoPrevio.push(document.activeElement);
    E.pila.push(id);
    var d = $(id);
    d.style.webkitAnimation = d.style.animation = '';   // vuelve a la animación de CSS (crecerDesde la apaga)
    d.hidden = false;
    d.scrollTop = 0;
    d._origen = desde;
    if (window.innerWidth > window.innerHeight) crecerDesde(d, desde, 0);
    enfocar(primero || enfocables(d)[0]);
  }

  function cerrar() {
    var id = E.pila.pop();
    if (id) {
      var d = $(id), g = fantasma(d);
      // Vuelve hacia lo que lo abrió si sigue a la vista (horizontal); si no, se desvanece en su lugar
      if (g) animarSalida(g, window.innerWidth > window.innerHeight && !E.pila.length ? d._origen : null);
      d.hidden = true;
    }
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
      veloSaliente();
      if (prev && prev.getAttribute && prev.getAttribute('data-pest') && !$('pestanas').hidden && prev.offsetParent) { enfocar(prev); plazoPestanas(); }
      else enfocar($('btnMenu'));
    }
  }

  function cerrarTodo() { while (E.pila.length) cerrar(); }

  // ---------------------------------------------------------------------------
  // Movimiento (2.6): fundido cruzado, elemento compartido, ampliación y desenfoque.
  // Solo transform y opacity con transiciones CSS (Chromium 37 no tiene element.animate). El
  // desenfoque lo pone app.css únicamente donde el WebView lo soporta. Si el sistema pide reducir
  // el movimiento, todo aparece en su lugar sin animar.
  // ---------------------------------------------------------------------------
  var MOV_MS = 320, MOV_SALIDA_MS = 200, MOV_CURVA = 'cubic-bezier(.2, 0, 0, 1)';
  function sinMovimiento() {
    return !!(window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches);
  }
  function ponerTransform(el, t) { el.style.webkitTransform = t; el.style.transform = t; }
  function ponerTransicion(el, ms, curva) {
    var c = ms ? ms + 'ms ' + (curva || MOV_CURVA) : '';
    el.style.webkitTransition = c ? '-webkit-transform ' + c + ', opacity ' + c : '';
    el.style.transition = c ? 'transform ' + c + ', opacity ' + c : '';
  }
  function rectVisible(el) {
    if (!el || !el.getBoundingClientRect || !el.offsetParent) return null;
    var r = el.getBoundingClientRect();
    return r.width > 4 && r.height > 4 ? { left: r.left, top: r.top, width: r.width, height: r.height } : null;
  }
  /** Transformación que lleva el rectángulo `a` (posición final) al rectángulo `desde`. */
  function transformDesde(a, desde) {
    var dx = desde.left + desde.width / 2 - (a.left + a.width / 2), dy = desde.top + desde.height / 2 - (a.top + a.height / 2);
    return 'translate(' + dx.toFixed(1) + 'px,' + dy.toFixed(1) + 'px) scale(' + (desde.width / a.width).toFixed(4) + ',' + (desde.height / a.height).toFixed(4) + ')';
  }

  /**
   * Elemento compartido / transformación de contenedor: `el` ya está en su lugar final y crece
   * desde `desde` (el botón, la tarjeta o la vista previa que lo originó) mientras aparece.
   */
  function crecerDesde(el, desde, opacidadInicial) {
    if (sinMovimiento() || !desde) return false;
    // Reemplaza la animación «abrir» de CSS; se apaga antes de medir para no tomar su escala inicial
    el.style.webkitAnimation = el.style.animation = 'none';
    var a = rectVisible(el);
    if (!a) { el.style.webkitAnimation = el.style.animation = ''; return false; }
    ponerTransicion(el, 0);
    el.style.webkitTransformOrigin = el.style.transformOrigin = '50% 50%';
    ponerTransform(el, transformDesde(a, desde));
    if (opacidadInicial != null) el.style.opacity = String(opacidadInicial);
    void el.offsetWidth;   // fija el punto de partida antes de animar
    ponerTransicion(el, MOV_MS);
    ponerTransform(el, '');
    el.style.opacity = '';
    clearTimeout(el._movT);
    // En un diálogo la animación de CSS queda apagada hasta la próxima apertura (abrir la repone):
    // reponerla aquí la haría correr de nuevo.
    var esDialogo = /(^|\s)dialogo(\s|$)/.test(el.className);
    el._movT = setTimeout(function () {
      ponerTransicion(el, 0);
      if (!esDialogo) el.style.webkitAnimation = el.style.animation = '';
    }, MOV_MS + 60);
    return true;
  }

  /**
   * Copia visual (sin ids ni foco) de un elemento que se va, fija donde estaba, para animar su
   * salida sin demorar el cierre real: la lógica de diálogos y foco sigue siendo inmediata.
   */
  function fantasma(el) {
    var r = rectVisible(el);
    if (!r || sinMovimiento()) return null;
    var g = el.cloneNode(true), ids = g.querySelectorAll('[id]');
    g.removeAttribute('id');
    for (var i = 0; i < ids.length; i++) ids[i].removeAttribute('id');
    // La copia no lleva la contraseña ni el token escritos, ni se ofrece al autocompletado
    var campos = g.querySelectorAll('input, textarea, select');
    for (var k = 0; k < campos.length; k++) {
      if (campos[k].type === 'password') campos[k].value = '';
      campos[k].removeAttribute('data-k');
      campos[k].setAttribute('autocomplete', 'off');
      campos[k].tabIndex = -1;
    }
    g.setAttribute('aria-hidden', 'true');
    g.className += ' fantasma';
    var s = g.style;
    s.position = 'fixed'; s.left = r.left + 'px'; s.top = r.top + 'px'; s.width = r.width + 'px'; s.height = r.height + 'px';
    s.margin = '0'; s.maxWidth = 'none'; s.maxHeight = 'none'; s.zIndex = '30'; s.pointerEvents = 'none';
    s.webkitAnimation = s.animation = 'none';
    document.body.appendChild(g);
    g.scrollTop = el.scrollTop;
    return g;
  }
  function animarSalida(g, haciaRect) {
    if (!g) return;
    void g.offsetWidth;
    ponerTransicion(g, MOV_SALIDA_MS, 'cubic-bezier(.3, 0, .8, .15)');
    var a = rectVisible(g);
    ponerTransform(g, haciaRect && a ? transformDesde(a, haciaRect) : 'scale(.94)');
    g.style.opacity = '0';
    setTimeout(function () { if (g.parentNode) g.parentNode.removeChild(g); }, MOV_SALIDA_MS + 60);
  }
  /** Fundido de salida del velo de los diálogos (con su desenfoque) al cerrar el último. */
  function veloSaliente() {
    if (sinMovimiento()) return;
    var v = document.createElement('div');
    v.className = 'capa-fantasma';
    v.setAttribute('aria-hidden', 'true');
    document.body.appendChild(v);
    void v.offsetWidth;
    v.style.opacity = '0';
    setTimeout(function () { if (v.parentNode) v.parentNode.removeChild(v); }, MOV_SALIDA_MS + 60);
  }

  // ---------------------------------------------------------------------------
  // Datos extra (2.5.1): delta, sensor (LibreLinkUp) y bomba/lazo (Nightscout)
  // ---------------------------------------------------------------------------
  /**
   * Cambio respecto de la lectura anterior, llevado a 5 minutos (como lo muestra Nightscout).
   * Solo si hay una lectura entre 2,5 y 10 min antes: con huecos más largos no se inventa.
   */
  function deltaDe(r) {
    if (!r || r.mgdl == null || r.time == null || !r.history) return null;
    var mejor = null, objetivo = r.time - 300;
    for (var i = 0; i < r.history.length; i++) {
      var p = r.history[i], dt = r.time - p.t;
      if (dt < 150 || dt > 600 || typeof p.v !== 'number') continue;
      if (!mejor || Math.abs(p.t - objetivo) < Math.abs(mejor.t - objetivo)) mejor = p;
    }
    if (!mejor) return null;
    var d = (r.mgdl - mejor.v) * 300 / (r.time - mejor.t);
    return Math.abs(d) > 100 ? null : d;
  }
  function textoDelta(d) {
    if (d == null || isNaN(d)) return '';
    var mmol = unidad() === 'mmol', v = mmol ? d / 18.0182 : Math.round(d);
    var s = mmol ? Math.abs(v).toFixed(1).replace('.', ',') : String(Math.abs(v));
    if (s === '0' || s === '0,0') return ' · \u00B10';
    return ' · ' + (v > 0 ? '+' : '\u2212') + s;
  }
  /** Número con hasta `dec` decimales, sin ceros sobrantes y con coma decimal. */
  function numCorto(v, dec) {
    var s = v.toFixed(dec);
    if (dec) s = s.replace(/0+$/, '').replace(/\.$/, '');
    return s.replace('.', ',').replace('-', '\u2212');
  }
  /** Chips del sensor y de la bomba. La bomba solo con un estado de hace menos de 30 min. */
  function pintarDatos(r, t) {
    var bombaOk = !!(r && typeof r.pumpAt === 'number' && t - r.pumpAt <= 1800 && t - r.pumpAt >= -600);
    texto('chipIob', bombaOk && typeof r.iob === 'number' ? 'IOB ' + numCorto(r.iob, 2) + ' U' : '');
    texto('chipCob', bombaOk && typeof r.cob === 'number' ? 'COB ' + Math.round(r.cob) + ' g' : '');
    var b = [], avisoB = false;
    if (bombaOk && typeof r.reservoir === 'number') { b.push('Reservorio ' + Math.round(r.reservoir) + ' U'); avisoB = r.reservoir < 20; }
    if (bombaOk && typeof r.pumpBattery === 'number') { b.push('batería ' + Math.round(r.pumpBattery) + ' %'); avisoB = avisoB || r.pumpBattery <= 20; }
    var cb = $('chipBomba');
    cb.textContent = b.length ? (b.length === 1 && b[0].charAt(0) === 'b' ? 'Bomba: ' : '') + b.join(' · ') : '';
    cb.className = 'chip chip-tonal chip-dato chip-toca' + (avisoB ? ' chip-aviso' : '');
    var cs = $('chipSensor'), txt = '', avisoS = false;
    if (r && typeof r.sensorStart === 'number' && t >= r.sensorStart) {
      var dia = Math.floor((t - r.sensorStart) / 86400) + 1;
      avisoS = dia >= 14;
      txt = 'Sensor día ' + dia + (avisoS ? ' · cambio pronto' : '');
    }
    cs.textContent = txt;
    cs.className = 'chip chip-tonal chip-dato chip-toca' + (avisoS ? ' chip-aviso' : '');
    // Brisa: los mismos datos como tarjetas (una tarjeta sin dato no se muestra)
    tarjetaDato('tIob', $('chipIob').textContent ? numCorto(r.iob, Math.abs(r.iob) >= 10 ? 1 : 2) : '', ' U', '', false);
    tarjetaDato('tCob', $('chipCob').textContent ? String(Math.round(r.cob)) : '', ' g', '', false);
    var res = bombaOk && typeof r.reservoir === 'number', bat = bombaOk && typeof r.pumpBattery === 'number';
    $('tBomba').title = res ? 'Reservorio de la bomba' : 'Batería de la bomba';
    tarjetaDato('tBomba', res ? String(Math.round(r.reservoir)) : (bat ? String(Math.round(r.pumpBattery)) : ''), res ? ' U' : ' %',
      res && bat ? 'bat. ' + Math.round(r.pumpBattery) + ' %' : (bat ? 'batería' : ''), avisoB);
    tarjetaDato('tSensor', txt ? String(dia) : '', '', avisoS ? 'cambiar' : '', avisoS);
    var hay = !!($('tIobV').textContent || $('tCobV').textContent || $('tBombaV').textContent || txt);
    if (hay !== !!E.conTiles) { E.conTiles = hay; aplicarClasesCuerpo(); ajustarValor(); }   // Brisa vertical: más alto para el gráfico
  }
  function tarjetaDato(id, valor, unidad, sub, aviso) {
    texto(id + 'V', valor);
    texto(id + 'U', valor ? unidad : '');
    if ($(id + 'S')) texto(id + 'S', sub);
    $(id).className = 'tile' + (id === 'tSensor' || id === 'tBomba' ? ' chip-toca' : '') + (valor ? '' : ' tile-vacia') + (aviso ? ' tile-aviso' : '');
  }

  /** Fundido cruzado del número: el anterior se va (achicándose y, donde se puede, desenfocado) y el nuevo llega ampliado. */
  /**
   * Cambia el texto y devuelve la función que inicia el fundido (o null): se llama después de
   * ajustarValor, para medir el número sin la copia saliente ni la ampliación de entrada.
   */
  function cruzarValor(nuevo) {
    var v = $('valor'), viejo = v.textContent;
    if (viejo === nuevo) return null;
    v.textContent = nuevo;
    if (sinMovimiento() || !viejo || viejo === '---' || !v.offsetWidth) return null;
    return function () { iniciarCruce(v, viejo); };
  }
  function iniciarCruce(v, viejo) {
    var g = document.createElement('span');
    g.className = 'valor valor-sale';
    g.setAttribute('aria-hidden', 'true');
    g.textContent = viejo;
    v.parentNode.appendChild(g);
    v.className = 'valor';
    void v.offsetWidth;
    v.className = 'valor valor-entra';
    clearTimeout(cruzarValor.t);
    cruzarValor.activo = true;
    cruzarValor.t = setTimeout(function () {
      var gs = document.querySelectorAll('.valor-sale');
      for (var i = 0; i < gs.length; i++) gs[i].parentNode.removeChild(gs[i]);
      v.className = 'valor';
      cruzarValor.activo = false;
      if (cruzarValor.remedir) { cruzarValor.remedir = false; ajustarValor(); }   // se midió durante el fundido
    }, 520);
  }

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
    if (mejor) { enfocar(mejor); return; }
    // Nada más hacia allá: en un diálogo largo (Novedades, Acerca de…) la flecha desplaza el contenido
    var d = arriba() ? $(arriba()) : null;
    if (d && (dir === 'aba' || dir === 'arr')) d.scrollTop += (dir === 'aba' ? 1 : -1) * Math.round(d.clientHeight * 0.4);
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
  // ---------------------------------------------------------------------------
  // Novedades: una vez al abrir la app actualizada (y desde Acerca de)
  // ---------------------------------------------------------------------------
  /** Lo que cambió, en palabras de quien la usa. Al subir de versión, reescribir esta lista. */
  var NOVEDADES = [   // [ícono, título, texto, solo si…]  ('alertas': donde hay alertas con sonido)
    ['i-sol', 'Desliza para moverte', 'En el teléfono: a la derecha, cómo fue la noche; a la izquierda, el resumen del día; hacia arriba, Familia; y hacia abajo, actualizar.'],
    ['i-avatar', 'Imagen de perfil', 'Un dibujo (hay 20, para todas las edades) o las iniciales antes del nombre y en Familia. Menú → Imagen de perfil.'],
    ['i-lampara', 'Lámpara y sensor a un toque', 'La lámpara junto al menú abre el modo velador y tocar los días del sensor abre «Sensor y bomba».'],
    ['i-pantalla', 'Pestañas en la TV', 'Con ▼ en el control aparecen abajo: Ahora, Resumen, Noche, Sensor, Familia, Velador y Menú.'],
    ['i-campana', 'Alerta «Sin datos»', 'Avisa si dejan de llegar lecturas (red, sensor o servicio caído). Viene encendida en instalaciones nuevas; si actualizaste, puedes encenderla en Menú → Alertas.', 'alertas']
  ];
  function abrirNovedades() {
    var h = '';
    for (var i = 0; i < NOVEDADES.length; i++) {
      var n = NOVEDADES[i];
      if (n[3] === 'alertas' && E.plat.alerts === false) continue;
      h += '<li><svg class="nov-ico" aria-hidden="true"><use xlink:href="#' + n[0] + '"/></svg><span><b>' + esc(n[1]) + '</b><span class="tenue">' + esc(n[2]) + '</span></span></li>';
    }
    $('novLista').innerHTML = h;
    texto('tNovedades', 'Lo nuevo en la ' + VERSION);
    datos.guardarPrefLocal('novedadesVistas', VERSION);
    datos.guardarPrefLocal('pistaGestos', '1');   // la lista ya explica los gestos
    abrir('dlgNovedades');
    $('dlgNovedades').scrollTop = 0;   // el foco va al botón de abajo: que se lea desde el título
  }
  /** Solo al actualizar (no en una instalación nueva) y si no hay otro aviso en pantalla. */
  function avisarNovedades() {
    if (datos.prefLocal('novedadesVistas') === VERSION || E.pila.length || E.velador || E.compactoNativo) return;
    abrirNovedades();
  }

  function abrirAviso() {
    $('btnAvisoSalir').hidden = !E.plat.canExit;
    $('avisoSinDatos').hidden = E.plat.alerts === false;   // iPhone: sin alertas con sonido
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
    textoHistorial();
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
    $('itemAlertas').hidden = E.plat.alerts === false;     // iPhone: todavía sin alertas propias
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
    else if (a === 'historial') abrirHistorial();
    else if (a === 'dia') abrirDia();
    else if (a === 'noche') abrirNoche();
    else if (a === 'sensor') abrirSensor();
    else if (a === 'familia') abrirFamilia();
    else if (a === 'avatar') abrirAvatar();
    else if (a === 'velador') entrarVelador();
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

  /** Minutos automáticos para el dato viejo según la fuente (igual que Settings.staleDefault). */
  function viejoAuto(f) { return f === 'ns' ? 10 : 5; }

  function elegirFuenteAjustes(f) {
    E.ajFuente = f;
    // Sin un valor elegido, el deslizador muestra el automático de la fuente marcada.
    if (!E.ajViejoTocado && !cfg().staleMinSet) ponerDeslizador('ajViejo', viejoAuto(f));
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

  /** Versión para decidir si el modo automático sigue al sistema: el iPhone siempre lo informa. */
  function sdkTema() { return E.plat.platform === 'ios' ? 29 : (E.plat.sdk || 0); }

  function abrirAjustes() {
    var c = cfg();
    E.plat = datos.plataforma() || {};
    E.ajViejoTocado = false;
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
    $('ajAlertas').hidden = E.plat.alerts === false;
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
    if (E.ajViejoTocado) cambios.staleMin = num($('ajViejo').value, c.staleMin);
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
    // Mismo lenguaje que el mini gráfico de cada estilo: banda tenue del rango, límites punteados,
    // línea del color de acento y solo los puntos fuera de rango marcados. Curva suma el área bajo
    // la línea; Brisa, las zonas fuera de rango achuradas y el halo.
    var cls = cuerpo.className, brisa = cls.indexOf('d-brisa') >= 0, curva = cls.indexOf('d-curva') >= 0;
    var ancho = W - L - R, yA = Y(c.high), yB = Y(c.low);
    var h = '<svg viewBox="0 0 ' + W + ' ' + H + '" role="img" aria-label="Gráfico de glucosa"><defs>' +
      '<linearGradient id="grafArea" class="acento" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="currentColor" stop-opacity=".32"/>' +
      '<stop offset="1" stop-color="currentColor" stop-opacity="0"/></linearGradient>' +
      '<pattern id="grafRaya" width="12" height="12" patternUnits="userSpaceOnUse" patternTransform="rotate(45)">' +
      '<line class="graf-raya" x1="0" y1="0" x2="0" y2="12"/></pattern></defs>';
    if (brisa) {
      h += '<rect fill="url(#grafRaya)" x="' + L + '" width="' + ancho + '" y="' + T + '" height="' + Math.max(0, yA - T).toFixed(1) + '"/>' +
        '<rect fill="url(#grafRaya)" x="' + L + '" width="' + ancho + '" y="' + yB.toFixed(1) + '" height="' + Math.max(0, H - B - yB).toFixed(1) + '"/>';
    } else {
      h += '<rect class="spark-banda graf-banda" x="' + L + '" width="' + ancho + '" y="' + yA.toFixed(1) + '" height="' + Math.max(0, yB - yA).toFixed(1) + '" rx="10"/>';
    }
    var lims = [[c.urgLow, ' graf-lim-urg'], [c.low, ''], [c.high, ''], [c.urgHigh, ' graf-lim-urg']];
    for (i = 0; i < lims.length; i++) {
      var yl = Y(lims[i][0]).toFixed(1);
      h += '<line class="graf-rejilla graf-lim' + lims[i][1] + '" vector-effect="non-scaling-stroke" x1="' + L + '" x2="' + (W - R) + '" y1="' + yl + '" y2="' + yl + '"/>';
      h += '<text class="graf-eje' + lims[i][1] + '" x="' + (L - 12) + '" y="' + (+yl + 7).toFixed(1) + '" text-anchor="end">' + txtValor(lims[i][0]) + '</text>';
    }
    var paso = horas <= 3 ? 1800 : (horas <= 6 ? 3600 : 7200);
    for (var x = Math.ceil(t0 / paso) * paso; x <= t; x += paso) {
      h += '<text class="graf-eje" x="' + X(x).toFixed(1) + '" y="' + (H - 12) + '" text-anchor="middle">' + horaTxt(new Date(x * 1000)) + '</text>';
    }
    if (!pts.length) {
      h += '<text class="graf-eje graf-vacio" x="' + (W / 2) + '" y="' + (H / 2) + '" text-anchor="middle">Sin lecturas en este período</text>';
    } else {
      var tramo = [], prev = null, capas = '', lineas = '';
      var salida = function () {
        if (tramo.length > 1) {
          var pt = tramo.join(' ');
          if (curva) capas += '<polygon class="acento" stroke="none" fill="url(#grafArea)" points="' + tramo[0].split(',')[0] + ',' + (H - B) + ' ' + pt + ' ' + tramo[tramo.length - 1].split(',')[0] + ',' + (H - B) + '"/>';
          if (brisa) capas += '<polyline class="acento graf-halo" vector-effect="non-scaling-stroke" points="' + pt + '"/>';
          lineas += '<polyline class="spark-curva graf-curva" vector-effect="non-scaling-stroke" points="' + pt + '"/>';
        }
        tramo = [];
      };
      for (i = 0; i < pts.length; i++) {
        if (prev && pts[i].t - prev.t > 25 * 60) salida();
        tramo.push(X(pts[i].t).toFixed(1) + ',' + Y(pts[i].v).toFixed(1));
        prev = pts[i];
      }
      salida();
      h += capas + lineas;
      // Fuera de rango: cada lectura con el color de su rango, para ver de un vistazo cuándo estuvo baja o alta
      var rad = horas <= 3 ? 5 : (horas <= 6 ? 4 : 3.2);
      for (i = 0; i < pts.length - 1; i++) {
        var k = clasificar(pts[i].v, c);
        if (k !== 'ok') h += '<circle class="r-' + k + ' graf-punto" cx="' + X(pts[i].t).toFixed(1) + '" cy="' + Y(pts[i].v).toFixed(1) + '" r="' + rad + '"/>';
      }
      var u = pts[pts.length - 1], ux = X(u.t).toFixed(1), uy = Y(u.v).toFixed(1);
      h += '<circle class="acento graf-anillo" cx="' + ux + '" cy="' + uy + '" r="16"/>' +
        '<circle class="r-' + clasificar(u.v, c) + ' graf-ultimo" cx="' + ux + '" cy="' + uy + '" r="8"/>';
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
  // Vistas: resumen del día, cómo fue la noche, sensor y bomba, familia y velador.
  // Los cálculos son de logica.js (probados en tests/resumen); aquí solo se pintan.
  // ---------------------------------------------------------------------------
  var NOMBRES_TRAMO = { ua: 'Urgente alta', a: 'Alta', ok: 'En rango', b: 'Baja', ub: 'Urgente baja' };
  var DIAS_SEM = ['domingo', 'lunes', 'martes', 'miércoles', 'jueves', 'viernes', 'sábado'];
  var MESES = ['enero', 'febrero', 'marzo', 'abril', 'mayo', 'junio', 'julio', 'agosto', 'septiembre', 'octubre', 'noviembre', 'diciembre'];

  /** Historial local (hasta 50 h) unido al de la última lectura, entre desde y hasta. */
  function puntosEntre(desde, hasta) {
    var h = datos.historial ? datos.historial(Math.min(50, Math.ceil((ahora() - desde) / 3600) + 1)) : null;
    return GVL.unirHistorial(h && h.glu, E.lectura && E.lectura.history, desde, hasta);
  }
  function durTxt(min) {
    min = Math.round(min);
    if (min < 60) return min + ' min';
    var h = Math.floor(min / 60), r = min % 60;
    return h + ' h' + (r ? ' ' + dos(r) : '');
  }
  function mismoDia(a, b) { return a.getFullYear() === b.getFullYear() && a.getMonth() === b.getMonth() && a.getDate() === b.getDate(); }
  /** «hoy», «mañana», «el miércoles» o «el 3 de enero». */
  function diaTxt(t) {
    var d = new Date(t * 1000), h = new Date(), m = new Date(h.getFullYear(), h.getMonth(), h.getDate() + 1);
    if (mismoDia(d, h)) return 'hoy';
    if (mismoDia(d, m)) return 'mañana';
    var ay = new Date(h.getFullYear(), h.getMonth(), h.getDate() - 1);
    if (mismoDia(d, ay)) return 'ayer';
    if (Math.abs(t - ahora()) < 6 * 86400) return 'el ' + DIAS_SEM[d.getDay()];
    return 'el ' + d.getDate() + ' de ' + MESES[d.getMonth()];
  }
  function cuandoTxt(t) { return diaTxt(t) + ' a las ' + horaTxt(new Date(t * 1000)); }
  /** «el miércoles por la tarde», «mañana en la noche»… */
  function parteDiaTxt(t) {
    var hh = new Date(t * 1000).getHours();
    var p = hh < 6 ? 'de madrugada' : (hh < 12 ? 'en la mañana' : (hh < 20 ? 'en la tarde' : 'en la noche'));
    return diaTxt(t) + ' ' + p;
  }
  function primerNombre() {
    var n = cfg().patientName || (E.lectura && E.lectura.patient) || '';
    return n ? n.split(' ')[0] : '';
  }
  function mayus(s) { return s ? s.charAt(0).toUpperCase() + s.slice(1) : s; }

  /** Color de un rango para las vistas (fondo oscuro fijo del diseño), con la paleta elegida. */
  function colR(k) {
    if (GVL.ESTADOS.indexOf(k) < 0) return esOscuroAhora() ? '#8C96A3' : '#6B7480';
    return colRango(k, esOscuroAhora(), !!ap().highContrast);
  }
  /** Color primario del tema (con el rango actual) y su texto encima: botones y la curva de la noche. */
  function colPrim() {
    var i = GVL.ESTADOS.indexOf(E.tema), a = ap(), s = GVL.semillasDe(a), osc = esOscuroAhora();
    var e = GVL.esquemaAcento(i < 0 ? GVL.NEUTRA : s.semillas[i], i < 0 ? 12 : s.croma, osc, !!a.highContrast);
    return { c: e.primary, on: e.onPrimary };
  }
  function rgba(hex, al) {
    var n = GVL.hexARgb(hex);
    if (n == null) return 'rgba(255,255,255,' + al + ')';
    return 'rgba(' + ((n >> 16) & 255) + ',' + ((n >> 8) & 255) + ',' + (n & 255) + ',' + al + ')';
  }
  /** Las vistas y el velador se dibujan en «px del diseño»: 1 em = 16 px × la escala de esta pantalla. */
  function escalarVistas() {
    var w = window.innerWidth, h = window.innerHeight, hor = w > h;
    var s = hor ? Math.min(w / 844, h / 390) : Math.min(w / 390, h / 844);
    var px = (16 * Math.max(.6, s)).toFixed(2) + 'px';
    var vs = document.querySelectorAll('.pv, .velador');
    for (var i = 0; i < vs.length; i++) vs[i].style.fontSize = px;
  }
  function esHorizontal() { return window.innerWidth > window.innerHeight; }
  function htmlTiles(lista) {
    var h = '<div class="v-tiles">';
    for (var i = 0; i < lista.length; i++) {
      h += '<div class="v-tile"><div class="v-tile-et">' + esc(lista[i][0]) + '</div><div class="v-tile-val"' +
        (lista[i][2] ? ' style="color:' + lista[i][2] + '"' : '') + '>' + esc(lista[i][1]) + '</div></div>';
    }
    return h + '</div>';
  }
  /** Minigráfico de una lista {t, v}: línea del color dado, sin ejes. */
  function svgSpark(hist, t1, horas, color, grosor, sinPunto) {
    var pts = [], i, t0 = t1 - horas * 3600;
    for (i = 0; hist && i < hist.length; i++) if (hist[i].t >= t0 && typeof hist[i].v === 'number') pts.push(hist[i]);
    if (pts.length < 2) return '';
    var mn = 1e9, mx = -1e9;
    for (i = 0; i < pts.length; i++) { mn = Math.min(mn, pts[i].v); mx = Math.max(mx, pts[i].v); }
    if (mx - mn < 40) { var m = (mx + mn) / 2; mn = m - 20; mx = m + 20; }
    var W = 120, H = 50, d = '';
    for (i = 0; i < pts.length; i++) {
      var x = 3 + (pts[i].t - t0) / (t1 - t0) * (W - 6), y = 5 + (1 - (pts[i].v - mn) / (mx - mn)) * (H - 10);
      d += (i ? ' L' : 'M') + x.toFixed(1) + ',' + y.toFixed(1);
    }
    return '<svg viewBox="0 0 ' + W + ' ' + H + '" preserveAspectRatio="none" aria-hidden="true"><path d="' + d + '" fill="none" stroke="' + color +
      '" stroke-width="' + (grosor || 3) + '" stroke-linecap="round" stroke-linejoin="round" vector-effect="non-scaling-stroke"/></svg>';
  }

  /** Aviso si el historial no cubre todo el período (la app guarda lo que va viendo). */
  function htmlCobertura(pts, desde) {
    var apagado = !(datos.estadoHistorial() || {}).activo, h = '';
    if (pts.length && pts[0].t - desde >= 45 * 60) {
      h = '<p class="v-ayuda">Hay datos desde las ' + horaTxt(new Date(pts[0].t * 1000)) + '. LibreLinkUp y Nightscout entregan solo las últimas 12 horas' +
        (apagado ? '.' : '; GlucoVista guarda las lecturas que va viendo mientras está abierta.') + '</p>';
    }
    if (apagado) h += htmlOfertaHistorial();
    return h;
  }
  /** Con el historial apagado (como viene): explicar y ofrecer encenderlo, nunca encenderlo solo. */
  function htmlOfertaHistorial() {
    return '<div class="res-oferta"><p>Para ver días y noches completos, GlucoVista puede guardar en este equipo las lecturas de las últimas 50 horas, cifradas. ' +
      'Nunca salen del equipo y puedes borrarlas cuando quieras. Viene apagado.</p>' +
      '<button class="v-btn-borde" type="button" data-hist-on="1">Guardar el historial en este equipo</button></div>';
  }

  // ---- Resumen del día (diseño «Hoy hasta ahora»)
  function abrirDia() {
    escalarVistas();
    abrir('dlgDia');
    pintarDia();
  }
  function pintarDia() {
    var c = cfg(), t = ahora(), desde = GVL.inicioDia(t), i;
    var pts = puntosEntre(desde, t), r = GVL.resumir(pts, c, t);
    texto('diaSub', '00:00 – ' + horaTxt(new Date(t * 1000)) + ' · ' + r.n + ' lecturas');
    if (!pts.length) {
      $('diaCuerpo').innerHTML = '<div class="v-vacio"><p>Todavía no hay lecturas de hoy.</p></div>' + htmlCobertura(pts, desde);
      return;
    }
    var orden = ['ua', 'a', 'ok', 'b', 'ub'], barra = '', ley = '', etBarra = [];
    for (i = 0; i < orden.length; i++) {
      var k = orden[i], p = GVL.pct(r.min[k], r.total), w = r.total > 0 ? r.min[k] / r.total * 100 : 0;
      if (w > 0) barra += '<i style="width:' + w.toFixed(2) + '%;background-color:' + colR(k) + '"></i>';
      var dur = k !== 'ok' && r.min[k] >= 1 ? ' · ' + durTxt(r.min[k]) : '';
      ley += '<li><span class="d-ley-n"><b style="color:' + colR(k) + '">■</b> ' + NOMBRES_TRAMO[k] + '</span><span class="d-ley-v">' + p + ' %' + dur + '</span></li>';
      etBarra.push(NOMBRES_TRAMO[k].toLowerCase() + ' ' + p + ' %');
    }
    var bajas = 0;
    for (i = 0; i < r.episodios.length; i++) if (r.episodios[i].tipo === 'baja') bajas++;
    // El día por horas: promedio de cada hora, del color de su rango
    var nh = Math.max(1, Math.min(24, Math.floor((t - desde) / 3600) + 1)), suma = [], cuenta = [], barras = '', ejes = '';
    for (i = 0; i < nh; i++) { suma[i] = 0; cuenta[i] = 0; }
    for (i = 0; i < pts.length; i++) {
      var hh = Math.floor((pts[i].t - desde) / 3600);
      if (hh >= 0 && hh < nh) { suma[hh] += pts[i].v; cuenta[hh]++; }
    }
    for (i = 0; i < nh; i++) {
      if (cuenta[i]) {
        var prom = suma[i] / cuenta[i], alto = Math.max(6, Math.min(100, prom / 270 * 100));
        barras += '<i style="height:' + alto.toFixed(0) + '%;background-color:' + colR(clasificar(prom, c)) + '"></i>';
      } else barras += '<i class="d-hueco"></i>';
      ejes += '<span>' + (i % 6 === 0 ? dos(i) : '') + '</span>';
    }
    $('diaCuerpo').innerHTML =
      '<div class="d-fila">' +
        '<div class="v-card d-tir">' +
          '<div class="d-tir-cab"><span class="d-tir-pct" style="color:' + colR('ok') + '">' + GVL.pct(r.min.ok, r.total) + '%</span>' +
          '<span class="d-tir-et">del tiempo en rango<br>(' + txtValor(c.low) + '–' + txtValor(c.high) + ' ' + GVL.nombreUnidad(unidad()) + ')</span></div>' +
          '<div class="d-barra" role="img" aria-label="' + esc(mayus(etBarra.join(', '))) + '">' + barra + '</div>' +
          '<ul class="d-ley">' + ley + '</ul>' +
        '</div>' +
        '<div class="d-der">' +
          htmlTiles([['Promedio', txtValor(r.prom)], ['Mín · máx', txtValor(r.minimo) + ' · ' + txtValor(r.maximo)], ['Bajas', String(bajas)]]) +
          '<section class="v-panel d-horas"><h2 class="v-h2">El día por horas</h2>' +
            '<div class="d-barras" role="img" aria-label="Barras por hora del color del rango promedio">' + barras + '</div>' +
            '<div class="d-ejes" aria-hidden="true">' + ejes + '</div></section>' +
        '</div>' +
      '</div>' +
      htmlCobertura(pts, desde) +
      '<p class="v-nota">Resumen informativo. No reemplaza los informes de tu equipo de salud.</p>';
  }

  // ---- Cómo fue la noche (diseño «Buenos días»)
  function ventanaDeNoche() {
    var c = cfg();
    return GVL.ventanaNoche(Math.floor(ahora()), minDe(c.nightFrom, 22 * 60), minDe(c.nightTo, 7 * 60));
  }
  function abrirNoche() {
    escalarVistas();
    abrir('dlgNoche');
    pintarNoche();
  }
  function pintarNoche() {
    var c = cfg(), t = ahora(), v = ventanaDeNoche(), hasta = Math.min(t, v.fin);
    var pts = puntosEntre(v.ini, hasta), r = GVL.resumir(pts, c, hasta), i;
    var hh = new Date(t * 1000).getHours();
    var kicker = v.enCurso ? 'NOCHE EN CURSO' : (hh >= 5 && hh < 13 ? 'BUENOS DÍAS' : 'ANOCHE');
    var nombre = primerNombre(), bajas = [], altas = [];
    for (i = 0; i < r.episodios.length; i++) (r.episodios[i].tipo === 'baja' ? bajas : altas).push(r.episodios[i]);
    var frase;
    if (!pts.length) frase = 'Sin lecturas de la noche';
    else if (bajas.length) frase = (nombre ? nombre + ' tuvo ' : 'Hubo ') + (bajas.length === 1 ? 'una baja' : bajas.length + ' bajas') + (v.enCurso ? ' esta noche' : ' en la noche');
    else if (altas.length) frase = (nombre ? nombre + ' estuvo' : 'Estuvo') + ' alta parte de la noche';
    else frase = (nombre ? nombre + ' ' : '') + (v.enCurso ? 'va con una noche tranquila' : 'pasó una noche tranquila');
    var dIni = new Date(v.ini * 1000), dFin = new Date(v.fin * 1000), horas = Math.round((v.fin - v.ini) / 360) / 10;
    var sub = horaTxt(dIni) + ' – ' + horaTxt(dFin) + ' · ' + String(horas).replace('.', ',') + ' horas' + (v.enCurso ? ' · en curso' : '');
    var tiles = pts.length ?
      [['En rango', GVL.pct(r.min.ok, r.total) + '%', colR('ok')], ['Más baja', txtValor(r.minimo), colR(clasificar(r.minimo, c))], ['Bajas', String(bajas.length)]] :
      [['En rango', '—'], ['Más baja', '—'], ['Bajas', '—']];
    // Lo que pasó: primero las bajas, después las altas
    var evs = bajas.concat(altas), max = esHorizontal() ? 2 : 3, lista = '', uni = GVL.nombreUnidad(unidad());
    for (i = 0; i < evs.length && i < max; i++) {
      var e = evs[i], baja = e.tipo === 'baja', col = colR(baja ? (e.urgente ? 'ub' : 'b') : (e.urgente ? 'ua' : 'a'));
      var txt = baja ? (e.urgente ? 'Urgente baja: llegó a ' : 'Baja a ') + txtValor(e.extremo) + ' ' + uni + ' a las ' + horaTxt(new Date(e.tExtremo * 1000)) + ', durante ' + durTxt(e.dur) + '.'
        : 'Subió hasta ' + txtValor(e.extremo) + (e.urgente ? ' (urgente alta)' : '') + ' a las ' + horaTxt(new Date(e.tExtremo * 1000)) + '; estuvo alta ' + durTxt(e.dur) + '.';
      lista += '<div class="n-ev"' + (baja ? ' style="background-color:' + rgba(col, .1) + ';border-color:' + rgba(col, .35) + '"' : '') + '>' +
        '<span class="n-ev-hora"' + (baja ? ' style="color:' + col + '"' : '') + '>' + horaTxt(new Date(e.ini * 1000)) + '</span><span class="n-ev-txt">' + esc(txt) + '</span></div>';
    }
    if (evs.length > max) lista += '<p class="n-mas">y ' + (evs.length - max) + ' más</p>';
    if (pts.length && !evs.length) lista = '<div class="n-ev"><span class="n-ev-txt">Sin bajas ni altas largas: nada que revisar.</span></div>';
    if (!pts.length) lista = '<div class="n-ev"><span class="n-ev-txt">No hay lecturas de esa noche.</span></div>';
    var pr = colPrim(), btn = 'type="button" style="background-color:' + pr.c + ';color:' + pr.on + '" data-cerrar>Ver pantalla de ahora</button>';
    $('nocheCuerpo').innerHTML =
      '<div class="n-izq">' +
        '<div class="n-cab"><span class="v-kicker">' + kicker + '</span><h1 class="n-tit" id="tNoche">' + esc(mayus(frase)) + '</h1><span class="v-sub">' + sub + '</span>' +
          '<button class="v-x" type="button" data-cerrar aria-label="Cerrar"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M6 6l12 12M18 6L6 18"/></svg></button></div>' +
        htmlTiles(tiles) +
        '<button class="v-btn-lleno n-btn-h" ' + btn +
      '</div>' +
      '<div class="n-der">' +
        '<section class="v-panel n-graf-card"><h2 class="v-h2">La noche completa</h2><div class="n-graf" id="nocheGraf"></div></section>' +
        '<section class="n-eventos"><h2 class="v-h2">Lo que pasó</h2>' + lista + htmlCobertura(pts, v.ini) + '</section>' +
      '</div>' +
      '<button class="v-btn-lleno n-btn-v" ' + btn;
    dibujarNoche($('nocheGraf'), pts, v.ini, v.fin, bajas, r);
  }
  /** Gráfico de la noche como el diseño: banda del rango, tramos de baja sombreados, línea azul y punto en la más baja. */
  function dibujarNoche(caja, pts, t0, t1, bajas, r) {
    var c = cfg(), W = Math.max(200, caja.clientWidth || 320), H = Math.max(90, caja.clientHeight || 160), i;
    var fs = parseFloat(window.getComputedStyle ? window.getComputedStyle(caja).fontSize : 16) || 16;
    var et = fs * .75, B = et * 1.7, minV = 40, maxV = 250;
    for (i = 0; i < pts.length; i++) if (pts[i].v + 15 > maxV) maxV = Math.min(400, pts[i].v + 15);
    function X(t) { return (t - t0) / Math.max(1, t1 - t0) * W; }
    function Y(v) { return 4 + (1 - (Math.max(minV, Math.min(maxV, v)) - minV) / (maxV - minV)) * (H - 4 - B); }
    var yA = Y(c.high), yB = Y(c.low), cb = colR('b');
    var h = '<svg viewBox="0 0 ' + W + ' ' + H + '" role="img" aria-label="Glucosa de la noche">' +
      '<rect x="0" y="' + yA.toFixed(1) + '" width="' + W + '" height="' + Math.max(0, yB - yA).toFixed(1) + '" rx="6" fill="' + rgba(colR('ok'), .08) + '"/>';
    for (i = 0; i < bajas.length; i++) {
      var xa = X(bajas[i].ini), xb = Math.max(xa + fs * .4, X(bajas[i].ini + bajas[i].dur * 60));
      h += '<rect x="' + xa.toFixed(1) + '" y="0" width="' + (xb - xa).toFixed(1) + '" height="' + (H - B + 2).toFixed(1) + '" fill="' + rgba(cb, .14) + '"/>';
    }
    if (pts.length) {
      var d = '', tramo = [];
      var cerrarTramo = function () {        // curva suave: cuadráticas por los puntos medios
        var n = tramo.length, j, f = function (q) { return q[0].toFixed(1) + ',' + q[1].toFixed(1); };
        if (!n) return;
        d += ' M' + f(tramo[0]);
        for (j = 1; j < n - 1; j++) d += ' Q' + f(tramo[j]) + ' ' + f([(tramo[j][0] + tramo[j + 1][0]) / 2, (tramo[j][1] + tramo[j + 1][1]) / 2]);
        if (n > 1) d += ' L' + f(tramo[n - 1]);
        tramo = [];
      };
      for (i = 0; i < pts.length; i++) {
        if (i && pts[i].t - pts[i - 1].t > 25 * 60) cerrarTramo();
        tramo.push([X(pts[i].t), Y(pts[i].v)]);
      }
      cerrarTramo();
      h += '<path d="' + d + '" fill="none" stroke="' + colPrim().c + '" stroke-width="' + (fs * .22).toFixed(1) + '" stroke-linecap="round" stroke-linejoin="round"/>';
      if (r.minimo < c.low) {
        for (i = 0; i < pts.length; i++) if (pts[i].v === r.minimo) break;
        if (i < pts.length) h += '<circle cx="' + X(pts[i].t).toFixed(1) + '" cy="' + Y(pts[i].v).toFixed(1) + '" r="' + (fs * .375).toFixed(1) + '" fill="' + colR(clasificar(r.minimo, c)) + '" stroke="' + '#fff' + '" stroke-width="2"/>';
      }
    } else {
      h += '<text x="' + (W / 2) + '" y="' + ((H - B) / 2) + '" text-anchor="middle" fill="currentColor" opacity=".72" font-size="' + (fs * .85).toFixed(1) + '">Sin lecturas en este período</text>';
    }
    var paso = (t1 - t0) > 6 * 3600 ? 3 * 3600 : 3600;
    for (var x = t0; x <= t1 + 1; x += paso) {
      var anc = x === t0 ? 'start' : (x + paso > t1 + 1 ? 'end' : 'middle');
      h += '<text x="' + Math.min(W, X(x)).toFixed(1) + '" y="' + (H - 3).toFixed(1) + '" text-anchor="' + anc + '" fill="currentColor" opacity=".72" font-family="Roboto Mono, DejaVu Sans Mono, monospace" font-size="' + et.toFixed(1) + '">' + horaTxt(new Date(x * 1000)) + '</text>';
    }
    caja.innerHTML = h + '</svg>';
  }

  // ---- Sensor y bomba (diseño «Próximos cambios»)
  function abrirSensor() {
    escalarVistas();
    abrir('dlgSensor');
    pintarSensor();
  }
  function diasSensor() { return datos.prefLocal('sensorDias') === '15' ? 15 : 14; }
  function htmlSCard(tit, dato, cuerpo, txt, aviso, extra) {
    var ca = colR('a');
    return '<div class="s-card' + (aviso ? ' s-aviso' : '') + '"' + (aviso ? ' style="background-color:' + rgba(ca, .1) + ';border-color:' + rgba(ca, .4) + ';color:' + ca + '"' : '') + '>' +
      '<div class="s-cab"><h2 class="s-tit">' + tit + '</h2>' + (dato ? '<span class="s-dato"' + (aviso ? ' style="color:' + ca + '"' : '') + '>' + dato + '</span>' : '') + '</div>' +
      (cuerpo || '') + '<p class="s-txt">' + esc(txt) + '</p>' + (extra || '') + '</div>';
  }
  function htmlBarraS(pct, col) {
    return '<div class="s-barra"><i style="width:' + Math.max(0, Math.min(100, pct)).toFixed(0) + '%;background-color:' + col + '"></i></div>';
  }
  function pintarSensor() {
    var r = E.lectura, t = ahora(), h = '';
    var s = GVL.infoSensor(r && r.sensorStart, t, diasSensor());
    if (s) {
      var txt, aviso = false, dia = Math.min(s.dia, s.dias), segs = '', ca = colR('a');
      if (s.quedanH <= 0) { txt = 'Ya cumplió sus ' + s.dias + ' días: cámbialo.'; aviso = true; }
      else if (s.quedanH <= 36) { txt = 'Vence ' + cuandoTxt(s.vence) + '. Ten uno nuevo a mano' + (s.quedanH <= 24 && new Date(t * 1000).getHours() >= 12 ? ' esta noche.' : '.'); aviso = true; }
      else txt = 'Vence ' + cuandoTxt(s.vence) + '.';
      for (var i = 0; i < s.dias; i++) segs += '<i' + (i < dia ? ' style="background-color:' + (aviso ? ca : colR('ok')) + '"' : '') + '></i>';
      var otro = s.dias === 14 ? 15 : 14;
      h += htmlSCard('Sensor', '<b>día ' + dia + '</b> <small>de ' + s.dias + '</small>',
        '<div class="s-segs" role="img" aria-label="' + dia + ' de ' + s.dias + ' días usados">' + segs + '</div>', txt, aviso,
        '<button type="button" class="s-dur" data-sd="' + otro + '">Mi sensor dura ' + otro + ' días</button>');
    } else {
      h += htmlSCard('Sensor', '', '', 'Sin datos del sensor. LibreLinkUp informa cuándo se puso; Nightscout no.', false);
    }
    var bombaOk = !!(r && typeof r.pumpAt === 'number' && t - r.pumpAt <= 1800 && t - r.pumpAt >= -600);
    if (bombaOk && typeof r.reservoir === 'number') {
      var hist = datos.historial ? datos.historial(72) : null;
      var res = hist && hist.res ? hist.res.slice() : [];
      res.push([r.pumpAt, r.reservoir]);
      var co = GVL.consumoReservorio(res, t), rtxt, ravi = r.reservoir < 20;
      if (co) {
        var fin = t + r.reservoir / co.porDia * 86400, dias = Math.max(1, Math.round(co.horas / 24));
        rtxt = 'Al ritmo ' + (co.horas >= 36 ? 'de los últimos ' + dias + ' días' : 'de las últimas ' + Math.round(co.horas) + ' horas') + ' (≈ ' + Math.round(co.porDia) + ' U/día) alcanza hasta ' + parteDiaTxt(fin) + '.';
        if (fin - t < 24 * 3600) ravi = true;
      } else {
        rtxt = (datos.estadoHistorial() || {}).activo ? 'Calculando el consumo: hacen falta unas horas de datos de la bomba.' :
          'Para estimar hasta cuándo alcanza, enciende Menú → Historial guardado.';
      }
      h += htmlSCard('Reservorio', '<b>' + Math.round(r.reservoir) + '</b> <small>U</small>', htmlBarraS(r.reservoir / Math.max(200, r.reservoir) * 100, ravi ? colR('a') : colR('ok')), rtxt, ravi);
    }
    if (bombaOk && typeof r.pumpBattery === 'number') {
      var b = Math.round(r.pumpBattery), btxt = b <= 20 ? 'Cámbiala o cárgala pronto.' : (b <= 35 ? 'Conviene tener una de repuesto a mano.' : 'Sin apuro.');
      h += htmlSCard('Batería de la bomba', '<b>' + b + '</b> <small>%</small>', htmlBarraS(b, b <= 20 ? colR('a') : colR('ok')), btxt, b <= 20);
    }
    if (!bombaOk) h += htmlSCard('Bomba', '', '', 'Sin datos de la bomba. Llegan desde Nightscout cuando la bomba o el lazo (Loop, AAPS, Medtronic) los suben.', false);
    $('sensorCuerpo').innerHTML = '<div class="s-cards">' + h + '</div>';
  }

  // ---- Familia
  function abrirFamilia() {
    escalarVistas();
    abrir('dlgFamilia');
    texto('famReloj', horaTxt(new Date()));
    if (!$('famLista').innerHTML) $('famLista').innerHTML = '<div class="v-vacio"><p>Cargando…</p></div>';
    leerFamilia();
  }
  function leerFamilia() {
    clearTimeout(E.famT);
    if (!datos.familia) { $('famLista').innerHTML = '<div class="v-vacio"><p>No disponible en esta versión.</p></div>'; return; }
    datos.familia(function (res) {
      if (arriba() !== 'dlgFamilia' && arriba() !== 'dlgFamAgregar') return;
      E.famUltimo = res || {};
      pintarFamilia(E.famUltimo);
      E.famT = setTimeout(function () { if (arriba() === 'dlgFamilia') leerFamilia(); }, 60000);
    });
  }
  function pintarFamilia(res) {
    var c = cfg(), t = ahora(), ps = res.personas || [], h = '', i;
    var llu = c.source === 'llu';
    texto('famReloj', horaTxt(new Date()));
    for (i = 0; i < ps.length; i++) {
      var p = ps[i], ok = p.ok && p.mgdl != null, viejo = !ok || p.stale;
      var k = ok ? clasificar(p.mgdl, c) : 'viejo', col = viejo ? '#8C96A3' : colR(k);
      var fuente = p.source === 'llu' ? 'LibreLinkUp' : (p.source === 'demo' ? 'DEMO' : 'Nightscout');
      var mins = p.time != null ? Math.max(0, Math.floor((t - p.time) / 60)) : null;
      var cab, sub = [];
      if (!viejo) {
        cab = fuente + (mins != null ? ' · ' + (mins <= 0 ? 'ahora' : mins + ' min') : '');
        sub.push(NOMBRES_RANGO[k].toLowerCase());
        var dl = textoDelta(deltaDe(p));
        if (dl) sub.push(dl.replace(/^ · /, ''));
        var si = GVL.infoSensor(p.sensorStart, t, diasSensor());
        if (si) sub.push('sensor día ' + si.dia);
        if (typeof p.iob === 'number' && typeof p.pumpAt === 'number' && t - p.pumpAt <= 1800) sub.push('IOB ' + numCorto(p.iob, 2) + ' U');
        if (typeof p.cob === 'number' && typeof p.pumpAt === 'number' && t - p.pumpAt <= 1800) sub.push('COB ' + Math.round(p.cob) + ' g');
      } else {
        cab = ok || mins != null ? 'sin datos ' + textoEdad(mins) : fuente;
        sub.push(p.error && !ok ? p.error : 'revisar sensor o teléfono');
      }
      var cabV = viejo ? '<span class="f-solo-v"> · ' + esc(sub.join(' · ')) + '</span>' : '';
      var elegible = p.id && !p.principal;
      var fondo = viejo ? 'rgba(128,128,128,.1)' : rgba(col, .1), borde = viejo ? 'rgba(128,128,128,.25)' : rgba(col, .35);
      h += '<article class="f-card' + (viejo ? ' f-viejo' : '') + (p.principal ? ' f-principal' : '') + (p.extra != null ? ' f-con-quitar' : '') + '" style="background-color:' + fondo + ';border-color:' + borde + '">' +
        '<button type="button" class="f-btn"' + (elegible ? ' data-fam="' + esc(p.id) + '"' : ' data-fam-cerrar="1"') +
          ' aria-label="' + esc((p.patient || 'Sin nombre') + ', ' + (p.mgdl != null ? txtValor(p.mgdl) : 'sin dato') + ', ' + sub.join(', ') + (elegible ? '. Tocar para verla en la pantalla principal' : '')) + '">' +
          '<span class="f-in">' +
          '<span class="f-txts"><span class="f-cab"><span class="f-quien">' + htmlAvatar(p.patient || '', 'f-av', col) + '<span class="f-nombre fam-nombre">' + esc(p.patient || 'Sin nombre') + '</span></span><span class="f-fuente">' + esc(cab) + cabV + '</span></span></span>' +
          '<span class="f-medio"><span class="f-valor' + (viejo && p.mgdl != null ? ' f-valor-tachado' : '') + '" style="color:' + col + '">' + (p.mgdl != null ? txtValor(p.mgdl) : '---') + '</span>' +
            (!viejo && p.trend != null ? '<span class="f-flecha" style="color:' + col + '">' + svgFlecha(p.trend) + '</span>' : '') +
            '<span class="f-spark">' + svgSpark(p.history, p.time || t, 2, col, 3) + '</span></span>' +
          '<span class="f-sub">' + esc(sub.join(' · ')) + '</span>' +
        '</span></button>' +
        (p.extra != null ? '<button type="button" class="f-quitar" data-fam-quitar="' + p.extra + '" aria-label="Quitar a ' + esc(p.patient || 'esta persona') + '">Quitar</button>' : '') +
        '</article>';
    }
    if (!ps.length) h = '<div class="v-vacio"><p>' + esc(res.error || 'Todavía no hay personas.') + '</p></div>';
    E.famNombres = [];
    for (i = 0; i < ps.length; i++) if (ps[i].patient) E.famNombres.push(String(ps[i].patient));
    $('famLista').innerHTML = h;
    var ay = res.aviso ? res.aviso + ' ' : '';
    ay += 'Cada tarjeta lleva el color de su rango y un dato viejo se ve tachado.';
    ay += llu ? ' Tocar a alguien que sigue tu cuenta de LibreLinkUp lo pone en la pantalla principal.' : '';
    texto('famAyuda', ay);
  }
  function clickFamilia(e) {
    var q = ancestro(e.target, 'data-fam-quitar');
    if (q) {
      var lista = datos.listaFamilia ? datos.listaFamilia() : [];
      var i = parseInt(q.getAttribute('data-fam-quitar'), 10), nom = lista[i] ? lista[i].nombre : 'esta persona';
      datos.quitarFamilia(i);
      toast('Se quitó a ' + nom);
      leerFamilia();
      return;
    }
    var b = ancestro(e.target, 'data-fam');
    if (b) {
      if (E.eligiendo) return;
      E.eligiendo = true;
      var nombre = (b.querySelector('.fam-nombre') || {}).textContent || '';
      toast('Cambiando a ' + nombre + '…', 2000);
      datos.elegirFamilia(b.getAttribute('data-fam'), function (r) {
        E.eligiendo = false;
        if (!r || r.ok === false) { toast((r && r.error) || 'No se pudo elegir.'); return; }
        E.config = datos.leerConfig() || E.config;      // el «Nombre a mostrar» era de la persona anterior
        cerrarTodo();
        E.lectura = null;
        render();
        toast('En la pantalla principal: ' + nombre);
        pedir(true);
      });
      return;
    }
    if (ancestro(e.target, 'data-fam-cerrar')) cerrarTodo();
  }
  function abrirAgregarFamilia() {
    $('famNombre').value = ''; $('famUrl').value = ''; $('famToken').value = '';
    $('famError').hidden = true;
    abrir('dlgFamAgregar', $('famNombre'));
  }
  function guardarFamilia() {
    var r = datos.agregarFamilia($('famNombre').value, $('famUrl').value, $('famToken').value);
    if (!r || !r.ok) { texto('famError', (r && r.error) || 'No se pudo agregar.'); $('famError').hidden = false; return; }
    $('famToken').value = '';
    cerrar();
    toast('Persona agregada');
    $('famLista').innerHTML = '<div class="v-vacio"><p>Cargando…</p></div>';
    leerFamilia();
  }

  // ---- Historial guardado (apagado por defecto)
  function abrirHistorial() {
    ponerSwitch($('ajHist'), !!(datos.estadoHistorial() || {}).activo);
    E.borrarHistPend = false;
    texto('btnBorrarHist', 'Borrar el historial guardado');
    abrir('dlgHistorial', $('ajHist'));
  }
  function textoHistorial() {
    texto('histSub', (datos.estadoHistorial() || {}).activo ? 'Encendido: lecturas cifradas solo en este equipo' : 'Apagado: no se guarda nada en este equipo');
  }

  // ---- Modo velador (diseño: negro, luz cálida y tenue)
  function entrarVelador() {
    cerrarTodo();
    E.velador = true;
    datos.guardarPrefLocal('velador', '1');
    escalarVistas();
    $('velador').hidden = false;
    E.velAyuda = true;
    pintarVelador();
    clearTimeout(E.velAyudaT);
    E.velAyudaT = setTimeout(function () { E.velAyuda = false; pintarVelador(); }, 6000);
  }
  function salirVelador() {
    E.velador = false;
    datos.guardarPrefLocal('velador', null);
    $('velador').hidden = true;
    render();
  }
  function pintarVelador() {
    if (!E.velador) return;
    var c = cfg(), r = E.lectura, t = ahora(), est = E.estado;
    var normal = NOMBRES_RANGO[est] != null, m = edadMin(r, t);
    var nombre = c.patientName || (r && r.patient) || '', hora = horaTxt(new Date());
    texto('velNombre', nombre); texto('velNombreH', nombre);
    $('velSep').style.display = nombre ? '' : 'none';
    texto('velHora', hora); texto('velHoraH', hora);
    texto('velValor', r && r.mgdl != null ? txtValor(r.mgdl) : '---');
    $('velFlecha').innerHTML = normal ? svgFlecha(r.trend) : '';
    var al = E.alerta && E.alerta.activa;
    var sub = normal ? ((r.trendText || NOMBRES_RANGO[est].toLowerCase()) + ' · ' + textoEdad(m)) : (est === 'viejo' ? 'Sin datos recientes · ' + textoEdad(m) : 'Esperando lecturas…');
    if (al) sub = (E.alerta.nombre || 'Alerta') + ' · toca para verla';
    texto('velSub', sub);
    var bajo = normal && (est === 'b' || est === 'ub'), alerta = bajo || (al && al !== 'a' && al !== 'ua');
    $('velador').className = 'velador' + (alerta ? ' vel-alerta' : '') + (est === 'viejo' ? ' vel-viejo' : '');
    $('velSpark').innerHTML = r ? svgSpark(r.history, r.time || t, 3, alerta ? 'rgba(26,10,0,.45)' : '#5C4030', 3) : '';
    $('velPie').innerHTML = '<span class="vel-pie-1">' + (E.velAyuda ? 'Toca la pantalla o pulsa Atrás para salir.' : 'Luz cálida y tenue para el dormitorio.') + '<br></span>' +
      'Si baja de ' + esc(txtValor(c.low)) + ' la pantalla se enciende en naranja.';
    // Contra el desgaste de la pantalla: el contenido se mueve un poco cada minuto
    if (c.burnIn !== false) {
      var min = Math.floor(t / 60);
      if (min !== E.velMin) {
        E.velMin = min;
        var dx = (Math.random() * 2 - 1) * 1.5, dy = (Math.random() * 2 - 1) * 1.5;
        $('velCaja').style.webkitTransform = $('velCaja').style.transform = 'translate(' + dx.toFixed(1) + 'vw,' + dy.toFixed(1) + 'vh)';
      }
    }
  }

  // ---------------------------------------------------------------------------
  // Imagen de perfil (avatar)
  // Un dibujo propio (símbolos #av-… de index.html) o las iniciales, por persona. Se guarda solo en
  // este equipo (preferencia local «avatares»), con la clave de un resumen del nombre: el archivo no
  // lista los nombres de la familia. Sin imagen elegida: la pantalla principal no cambia y Familia
  // muestra las iniciales.
  // ---------------------------------------------------------------------------
  var AVATARES = [
    ['pino', 'Pino'], ['montana', 'Montaña'], ['ola', 'Ola'], ['hoja', 'Hoja'], ['cactus', 'Cactus'],
    ['atardecer', 'Atardecer'], ['brujula', 'Brújula'], ['planeta', 'Planeta'], ['cafe', 'Café'], ['libro', 'Libro'],
    ['gota', 'Gota'], ['zorro', 'Zorro'], ['gato', 'Gato'], ['oso', 'Oso'], ['buho', 'Búho'],
    ['cohete', 'Cohete'], ['dino', 'Dinosaurio'], ['ballena', 'Ballena'], ['sol', 'Sol'], ['luna', 'Luna']
  ];
  var GRUPOS_AVATAR = [['Para todas las edades', 0, 10], ['Animales y personajes', 10, 20]];
  var COLORES_INI = ['#2F6FDE', '#8A4FD1', '#C2185B', '#B85C00', '#00796B', '#5D6B7A', '#1E7D32', '#AD1457'];
  var MAX_AVATARES = 40;

  function idAvatarValido(v) {
    if (v === 'ini') return true;
    for (var i = 0; i < AVATARES.length; i++) if (AVATARES[i][0] === v) return true;
    return false;
  }
  /** Resumen corto del nombre (no criptográfico: solo evita guardar los nombres en claro). */
  function claveAvatar(nombre) {
    var s = String(nombre || '').replace(/^\s+|\s+$/g, '').toLowerCase(), h = 5381;
    for (var i = 0; i < s.length; i++) h = ((h * 33) ^ s.charCodeAt(i)) >>> 0;
    return 'p' + h.toString(36);
  }
  function leerAvatares() {
    var m = null;
    try { m = JSON.parse(datos.prefLocal('avatares') || '{}'); } catch (e) { m = null; }
    var out = {};
    if (!m || typeof m !== 'object' || m instanceof Array) return out;
    for (var k in m) {
      if (Object.prototype.hasOwnProperty.call(m, k) && /^p[0-9a-z]{1,8}$/.test(k) && typeof m[k] === 'string' && idAvatarValido(m[k])) out[k] = m[k];
    }
    return out;
  }
  function avatarDe(nombre) { return leerAvatares()[claveAvatar(nombre)] || ''; }
  function guardarAvatar(nombre, valor) {
    var m = leerAvatares(), k = claveAvatar(nombre), n = 0, j;
    delete m[k];
    for (j in m) if (Object.prototype.hasOwnProperty.call(m, j)) n++;
    if (valor && idAvatarValido(valor) && n < MAX_AVATARES) m[k] = valor;
    datos.guardarPrefLocal('avatares', JSON.stringify(m));
  }
  function inicialesDe(nombre) {
    var p = String(nombre || '').replace(/^\s+|\s+$/g, '').split(/\s+/), s = '';
    for (var i = 0; i < p.length && s.length < 2; i++) if (p[i]) s += p[i].charAt(0).toUpperCase();
    return s || '?';
  }
  function colorIniciales(nombre) {
    var k = claveAvatar(nombre), h = 0;
    for (var i = 0; i < k.length; i++) h = (h * 31 + k.charCodeAt(i)) >>> 0;
    return COLORES_INI[h % COLORES_INI.length];
  }
  /** HTML del avatar: el dibujo elegido o las iniciales. anillo: color opcional del borde. */
  function htmlAvatar(nombre, clases, anillo, valor) {
    var v = valor == null ? avatarDe(nombre) : valor;
    var st = anillo ? 'box-shadow:0 0 0 .16rem ' + anillo + ';' : '';
    if (v && v !== 'ini') {
      return '<span class="avatar ' + (clases || '') + '" style="' + st + '" aria-hidden="true"><svg viewBox="0 0 100 100"><use xlink:href="#av-' + v + '"/></svg></span>';
    }
    return '<span class="avatar avatar-ini ' + (clases || '') + '" style="' + st + 'background-color:' + colorIniciales(nombre) + '" aria-hidden="true">' + esc(inicialesDe(nombre)) + '</span>';
  }
  function pintarAvatarPrincipal(nombre) {
    var v = avatarDe(nombre), b = $('btnAvatar'), clave = v ? v + '|' + nombre : '';
    if (b._clave === clave) return;
    b._clave = clave;
    b.hidden = !v;
    $('avatarPrin').outerHTML = v ? htmlAvatar(nombre, '', null, v).replace('<span class="avatar', '<span id="avatarPrin" class="avatar') : '<span class="avatar" id="avatarPrin"></span>';
  }
  function nombrePrincipal() { return cfg().patientName || (E.lectura && E.lectura.patient) || ''; }

  function abrirAvatar(nombre) {
    var prin = nombrePrincipal();
    E.avPersona = nombre != null ? String(nombre) : prin;
    var ps = [], vistos = {}, l = [prin].concat(E.famNombres || []);
    for (var i = 0; i < l.length; i++) {
      var k = claveAvatar(l[i]);
      if (!l[i] || vistos[k] || ps.length >= 6) continue;
      vistos[k] = 1;
      ps.push(l[i]);
    }
    E.avPersonas = ps;
    pintarSelectorAvatar();
    abrir('dlgAvatar', document.querySelector('#avGrid .av-op.on:not([data-av=""])') || document.querySelector('#avGrid .av-op'));
  }
  function pintarSelectorAvatar() {
    var actual = avatarDe(E.avPersona), nom = E.avPersona, h = '', i, g;
    texto('tAvatar', nom ? 'Imagen de ' + nom : 'Imagen de perfil');
    var ps = E.avPersonas || [], hp = '';
    for (i = 0; i < ps.length; i++) {
      var on = claveAvatar(ps[i]) === claveAvatar(nom);
      hp += '<button type="button" class="seg' + (on ? ' on' : '') + '" data-avp="' + i + '" aria-pressed="' + on + '">' + esc(ps[i]) + '</button>';
    }
    $('avPersonas').innerHTML = hp;
    $('avPersonas').hidden = ps.length < 2;
    function op(v, etiqueta, contenido) {
      var on = v === actual;
      return '<button type="button" class="av-op' + (on ? ' on' : '') + '" data-av="' + v + '" aria-pressed="' + on + '" aria-label="' + esc(etiqueta) + '">' +
        contenido + '<span class="av-et">' + esc(etiqueta) + '</span></button>';
    }
    for (g = 0; g < GRUPOS_AVATAR.length; g++) {
      h += '<p class="av-grupo">' + GRUPOS_AVATAR[g][0] + '</p><div class="av-fila">';
      for (i = GRUPOS_AVATAR[g][1]; i < GRUPOS_AVATAR[g][2]; i++) h += op(AVATARES[i][0], AVATARES[i][1], htmlAvatar(nom, '', null, AVATARES[i][0]));
      h += '</div>';
    }
    h += '<p class="av-grupo">Otras opciones</p><div class="av-fila">' +
      op('ini', 'Iniciales', htmlAvatar(nom, '', null, 'ini')) +
      op('', 'Ninguna', '<span class="avatar avatar-nada" aria-hidden="true"></span>') + '</div>';
    $('avGrid').innerHTML = h;
  }
  function clickAvatar(e) {
    var p = ancestro(e.target, 'data-avp');
    if (p) {
      E.avPersona = (E.avPersonas || [])[parseInt(p.getAttribute('data-avp'), 10)] || E.avPersona;
      pintarSelectorAvatar();
      enfocar(document.querySelector('#avPersonas [data-avp="' + p.getAttribute('data-avp') + '"]'));
      return;
    }
    var b = ancestro(e.target, 'data-av');
    if (!b) return;
    var v = b.getAttribute('data-av');
    guardarAvatar(E.avPersona, v);
    var desdeFam = E.pila.indexOf('dlgFamilia') >= 0;
    if (desdeFam) cerrar(); else cerrarTodo();   // desde Familia vuelve a Familia; desde el menú, a la pantalla
    toast(v ? 'Imagen guardada' : 'Sin imagen');
    render();
    if (desdeFam && E.famUltimo) pintarFamilia(E.famUltimo);
  }

  // ---------------------------------------------------------------------------
  // Navegación sin menú (2.6)
  // Teléfono: deslizar a la derecha trae «Cómo fue la noche», a la izquierda el resumen del día y
  // hacia arriba la familia; el gesto contrario las cierra. Hacia abajo pide una lectura nueva. La pantalla sigue al dedo y se confirma al
  // soltar pasado un umbral (o con un gesto rápido). Se ignoran los 24 px de cada borde (gestos del
  // sistema). TV: barra de pestañas abajo, que el control abre con ▼.
  // ---------------------------------------------------------------------------
  var GESTOS = {   // dirección del dedo -> vista que entra
    der: { abre: abrirNoche, dlg: 'dlgNoche', txt: 'Cómo fue la noche', ico: 'i-luna' },
    izq: { abre: abrirDia, dlg: 'dlgDia', txt: 'Resumen del día', ico: 'i-sol' },
    arr: { abre: abrirFamilia, dlg: 'dlgFamilia', txt: 'Familia', ico: 'i-personas' },
    aba: { abre: actualizarGesto, txt: 'Actualizar ahora', ico: 'i-actualizar' }
  };
  var GESTO_CIERRA = { dlgNoche: 'izq', dlgDia: 'der', dlgFamilia: 'aba' };
  var BORDE_INFERIOR = 40;   // barra de gestos del sistema abajo
  var BORDE_GESTO = 24;
  var G = null;   // gesto en curso

  function gestoInicio(e) {
    if (G && G.dir) gestoSoltar(true);   // un segundo dedo: el gesto en curso vuelve a su lugar
    G = null;
    if ((E.plat || {}).isTv === true || E.velador || !e.touches || e.touches.length !== 1 || cuerpo.className.indexOf('compacto') >= 0) return;
    var top = arriba();
    if (top ? !GESTO_CIERRA[top] : !cfg().configured) return;
    var tag = (e.target && e.target.tagName) || '';
    if (tag === 'INPUT' || tag === 'SELECT' || tag === 'TEXTAREA') return;
    for (var n = e.target; n && n !== document.body; n = n.parentNode) {   // algo que se desplaza de lado manda
      if (n.scrollWidth > n.clientWidth + 2 && /auto|scroll/.test(getComputedStyle(n).overflowX)) return;
    }
    var t = e.touches[0];
    G = { x0: t.clientX, y0: t.clientY, top: top, dir: null, dist: 0, v: 0, w: window.innerWidth, h: window.innerHeight };
  }
  function limiteGesto(g) {
    return g.dir === 'der' || g.dir === 'izq' ? Math.min(g.w * 0.28, 150) : Math.min(g.h * 0.16, 150);
  }
  function gestoMover(e) {
    if (!G) return;
    if (!e.touches || e.touches.length !== 1) { gestoSoltar(true); return; }
    var t = e.touches[0], dx = t.clientX - G.x0, dy = t.clientY - G.y0;
    if (!G.dir) {
      var ax = Math.abs(dx), ay = Math.abs(dy);
      if (ax < 10 && ay < 10) return;
      var d = ax > ay * 1.2 ? (dx > 0 ? 'der' : 'izq') : ay > ax * 1.2 ? (dy > 0 ? 'aba' : 'arr') : null;
      if ((d === 'der' || d === 'izq') && (G.x0 < BORDE_GESTO || G.x0 > G.w - BORDE_GESTO)) d = null;
      if (G.top) {
        var c = $(G.top);
        if (d !== GESTO_CIERRA[G.top]) d = null;
        else if (d === 'aba' && c.scrollTop > 2) d = null;   // primero vuelve al inicio de la lista
      } else if (!GESTOS[d] || (d === 'aba' && G.y0 < 40) || (d === 'arr' && G.y0 > G.h - BORDE_INFERIOR)) d = null;   // barras del sistema
      if (!d) { G = null; return; }
      G.dir = d;
      G.el = G.top ? $(G.top) : document.querySelector('#vista .contenido');
      clearTimeout(G.el._movT);
      clearTimeout(G.el._gestoT);
      ponerTransicion(G.el, 0);
      G.tp = Date.now();
      if (!G.top) mostrarPista(d);
    }
    e.preventDefault();
    var dist = Math.max(0, G.dir === 'der' ? dx : G.dir === 'izq' ? -dx : G.dir === 'aba' ? dy : -dy);
    var ahoraMs = Date.now(), dt = ahoraMs - G.tp;
    if (dt > 0) G.v = G.v * 0.4 + ((dist - G.dist) / dt) * 0.6;
    G.tp = ahoraMs;
    G.dist = dist;
    var p = Math.min(1, dist / limiteGesto(G)), signo = G.dir === 'der' || G.dir === 'aba' ? 1 : -1;
    var eje = G.dir === 'der' || G.dir === 'izq' ? 'X' : 'Y';
    if (G.top) {   // la vista abierta sigue al dedo hasta salir
      ponerTransform(G.el, 'translate' + eje + '(' + (signo * dist).toFixed(1) + 'px)');
    } else {       // la pantalla principal cede un poco y en el borde asoma a dónde lleva
      ponerTransform(G.el, 'translate' + eje + '(' + (signo * Math.min(dist, G.w) * 0.3).toFixed(1) + 'px)');
      G.el.style.opacity = String(1 - p * 0.35);
      moverPista(G, p);
    }
  }
  function gestoSoltar(cancelar) {
    var g = G;
    G = null;
    if (!g || !g.dir) return;
    var ok = !cancelar && (g.dist >= limiteGesto(g) || (g.v > 0.45 && g.dist > 40));
    if (g.top) {
      if (ok) sacarVista(g); else volverGesto(g.el);
      return;
    }
    ocultarPista();
    volverGesto(g.el);
    if (ok) { E.gestoFin = Date.now(); if (GESTOS[g.dir].dlg) entrarVista(g); else GESTOS[g.dir].abre(); }
  }
  /** Deslizar hacia abajo en la pantalla principal: pide una lectura nueva, como «Actualizar ahora». */
  function actualizarGesto() { toast('Actualizando…', 1500); pedir(true); }
  function volverGesto(el) {
    if (sinMovimiento()) { ponerTransicion(el, 0); ponerTransform(el, ''); el.style.opacity = ''; return; }
    ponerTransicion(el, 220);
    ponerTransform(el, '');
    el.style.opacity = '';
    clearTimeout(el._gestoT);
    el._gestoT = setTimeout(function () { ponerTransicion(el, 0); }, 280);
  }
  /** Abre la vista del gesto entrando desde el borde por el que asomaba. */
  function entrarVista(g) {
    var info = GESTOS[g.dir];
    if (document.activeElement && document.activeElement.blur) document.activeElement.blur();
    info.abre();
    var d = $(info.dlg);
    if (arriba() !== info.dlg || sinMovimiento()) return;
    d.style.webkitAnimation = d.style.animation = 'none';
    clearTimeout(d._movT);
    ponerTransicion(d, 0);
    var queda = Math.round((g.dir === 'arr' ? g.h : g.w) * 0.82);
    ponerTransform(d, g.dir === 'arr' ? 'translateY(' + queda + 'px)' : 'translateX(' + (g.dir === 'der' ? -queda : queda) + 'px)');
    void d.offsetWidth;
    ponerTransicion(d, MOV_MS);
    ponerTransform(d, '');
    d._movT = setTimeout(function () { ponerTransicion(d, 0); }, MOV_MS + 60);
  }
  /** Cierra la vista deslizándola fuera de la pantalla en la dirección del dedo. */
  function sacarVista(g) {
    var d = g.el, id = g.top;
    var fin = g.dir === 'izq' ? 'translateX(-' + g.w + 'px)' : g.dir === 'der' ? 'translateX(' + g.w + 'px)' : 'translateY(' + g.h + 'px)';
    function listo() {
      clearTimeout(d._gestoT);
      if (arriba() === id) { d.hidden = true; cerrar(); }   // oculta antes: sin la copia que se desvanece al centro
      ponerTransicion(d, 0);
      ponerTransform(d, '');
    }
    clearTimeout(d._movT);
    if (sinMovimiento()) { listo(); return; }
    ponerTransicion(d, 200);
    ponerTransform(d, fin);
    clearTimeout(d._gestoT);
    d._gestoT = setTimeout(listo, 210);
  }
  function mostrarPista(dir) {
    var info = GESTOS[dir], el = $('gestoPista');
    $('gestoIco').setAttributeNS('http://www.w3.org/1999/xlink', 'href', '#' + info.ico);
    texto('gestoTxt', info.txt);
    el.className = 'chip chip-tonal gesto-pista desde-' + (dir === 'der' ? 'izq' : dir === 'izq' ? 'der' : dir === 'aba' ? 'arr' : 'aba');
    el.style.opacity = '0';
    el.hidden = false;
    el._ancho = el.offsetWidth;
    el._alto = el.offsetHeight;
  }
  function moverPista(g, p) {
    var el = $('gestoPista'), t;
    if (g.dir === 'aba') t = 'translate(-50%,' + (-el._alto + p * (el._alto + 28)).toFixed(1) + 'px)';
    else if (g.dir === 'arr') t = 'translate(-50%,' + (el._alto - p * (el._alto + 28)).toFixed(1) + 'px)';
    else {
      var x = -el._ancho + p * (el._ancho + 14);
      t = 'translateX(' + (g.dir === 'der' ? x : -x).toFixed(1) + 'px)';
    }
    ponerTransform(el, t);
    el.style.opacity = String(Math.min(1, p * 1.6));
    clase(el, 'listo', p >= 1);
  }
  function ocultarPista() { var el = $('gestoPista'); el.hidden = true; ponerTransform(el, ''); }

  /** Primera vez en el teléfono: un aviso corto de los gestos nuevos. */
  function avisarGestos() {
    if ((E.plat || {}).isTv === true || !cfg().configured || arriba() || E.velador || datos.prefLocal('pistaGestos')) return;
    if (cuerpo.className.indexOf('compacto') >= 0) return;
    datos.guardarPrefLocal('pistaGestos', '1');
    toast('Nuevo: desliza a la derecha para ver la noche, a la izquierda el resumen del día, hacia arriba la familia y hacia abajo para actualizar.', 7000);
  }

  // ---- TV: pestañas
  function abrirPestanas(foco) {
    if (cuerpo.className.indexOf('con-pestanas') < 0 || arriba() || E.velador) return false;
    $('pestanas').hidden = false;
    clase($('pestReposo'), 'oculta', true);
    enfocar(foco || document.querySelector('#pestanas [data-pest="ahora"]'));
    plazoPestanas();
    return true;
  }
  function cerrarPestanas() {
    clearTimeout(E.pestT);
    var p = $('pestanas');
    if (p.hidden) return false;
    var dentro = p.contains(document.activeElement);
    p.hidden = true;
    clase($('pestReposo'), 'oculta', false);
    if (dentro && document.activeElement.blur) document.activeElement.blur();
    return true;
  }
  /** Sin tocar el control por un rato, la barra vuelve a reposo. */
  function plazoPestanas() {
    clearTimeout(E.pestT);
    E.pestT = setTimeout(function () { if (!arriba()) cerrarPestanas(); }, 10000);
  }
  function moverPestana(paso) {
    var l = document.querySelectorAll('#pestanas .pest'), i;
    for (i = 0; i < l.length; i++) if (l[i] === document.activeElement) break;
    i = Math.max(0, Math.min(l.length - 1, (i >= l.length ? 0 : i + paso)));
    enfocar(l[i]);
  }
  function elegirPestana(p) {
    clearTimeout(E.pestT);
    if (p === 'ahora') { cerrarPestanas(); return; }
    if (p === 'velador' || p === 'menu') { cerrarPestanas(); if (p === 'velador') entrarVelador(); else abrirMenu(); return; }
    var origen = document.activeElement;
    if (p === 'dia') abrirDia(); else if (p === 'noche') abrirNoche(); else if (p === 'sensor') abrirSensor(); else if (p === 'familia') abrirFamilia();
    if (!arriba()) enfocar(origen);
  }

  // ---------------------------------------------------------------------------
  // Alertas (ajustes)
  // ---------------------------------------------------------------------------
  function abrirAlertas() {
    var c = cfg(), al = c.alerts || {}, h = '';
    E.plat = datos.plataforma() || {};
    if (E.plat.alerts === false) return; // iPhone: no hay alertas con sonido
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
    $('apVentana').hidden = E.plat.floating === false;    // iPhone: no hay ventana flotante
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
    texto('apAutoTxt', E.plat.platform === 'ios' ?
      'Sigue el modo oscuro del iPhone. Estas horas se usan solo si el sistema no lo informa.' : sdkTema() >= 29 ?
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
    var previa = rectVisible(document.querySelector('#dlgApariencia .hero-mini'));
    var aPrincipal = E.pila.indexOf('dlgAjustes') < 0;
    if (!aPrincipal) { cerrar(); ponerRangos(); } else cerrarTodo();
    aplicarClasesCuerpo();
    aplicarNoche();
    render();
    if (aPrincipal) crecerDesde($('hero'), previa, null);   // elemento compartido: la vista previa pasa a ser la tarjeta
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
      if (E.velador && cuerpo.className.indexOf('compacto') < 0) { salirVelador(); return true; }
      if (!arriba() && cerrarPestanas()) return true;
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
    on($('famLista'), 'click', clickFamilia);
    function ofertaHist(e) {
      if (!ancestro(e.target, 'data-hist-on')) return;
      datos.activarHistorial(true);
      textoHistorial();
      toast('Listo: las lecturas se guardarán en este equipo');
      if (arriba() === 'dlgDia') pintarDia(); else if (arriba() === 'dlgNoche') pintarNoche();
    }
    on($('diaCuerpo'), 'click', ofertaHist);
    on($('nocheCuerpo'), 'click', ofertaHist);
    on($('btnFamAgregar'), 'click', abrirAgregarFamilia);
    on($('btnFamAgregarH'), 'click', abrirAgregarFamilia);
    on($('btnFamGuardar'), 'click', guardarFamilia);
    on($('velador'), 'click', function (e) {
      e.stopPropagation();
      salirVelador();
      if (!$('alerta').hidden) enfocar($('btnEntendido'));
    });
    on($('sensorCuerpo'), 'click', function (e) {
      var b = ancestro(e.target, 'data-sd');
      if (!b) return;
      datos.guardarPrefLocal('sensorDias', b.getAttribute('data-sd'));
      pintarSensor();
      enfocar(document.querySelector('#sensorCuerpo .s-dur'));
    });
    // Tocar el mini gráfico abre el gráfico grande, que crece desde la tarjeta (elemento compartido)
    var tarjetaSpark = document.querySelector('.card-spark');
    on(tarjetaSpark, 'click', function (e) {
      if (arriba() || !E.lectura) return;
      e.stopPropagation();
      abrir('dlgGrafico', document.querySelector('#segHoras [data-horas="' + E.horas + '"]'), tarjetaSpark);
      dibujarGrafico();
    });
    on($('segSpark'), 'click', function (e) {
      e.stopPropagation();   // no abrir el gráfico grande
      var b = ancestro(e.target, 'data-sh');
      if (b) elegirHoras(parseInt(b.getAttribute('data-sh'), 10));
    });
    on($('vista'), 'click', function () { if (!arriba() && !(E.gestoFin && Date.now() - E.gestoFin < 500)) abrirMenu(); });
    // Navegación sin menú: gestos (teléfono), lámpara, chips del sensor y la bomba, pestañas (TV)
    var zonasGesto = [$('vista'), $('capa')];
    for (var zg = 0; zg < zonasGesto.length; zg++) {
      on(zonasGesto[zg], 'touchstart', gestoInicio);
      on(zonasGesto[zg], 'touchmove', gestoMover);
      on(zonasGesto[zg], 'touchend', function () { gestoSoltar(false); });
      on(zonasGesto[zg], 'touchcancel', function () { gestoSoltar(true); });
    }
    on($('btnVelador'), 'click', function (e) { e.stopPropagation(); entrarVelador(); });
    on($('btnAvatar'), 'click', function (e) { e.stopPropagation(); if (!arriba()) abrirAvatar(); });
    on($('dlgAvatar'), 'click', clickAvatar);
    on($('btnFamImagenes'), 'click', function () { abrirAvatar(); });
    function chipSensor(e) { if (arriba()) return; e.stopPropagation(); abrirSensor(); }
    on($('chipSensor'), 'click', chipSensor);
    on($('chipBomba'), 'click', chipSensor);
    on($('tSensor'), 'click', chipSensor);   // Brisa: el sensor y la bomba van en tarjetas
    on($('tBomba'), 'click', chipSensor);
    on($('pestanas'), 'click', function (e) {
      e.stopPropagation();
      var b = ancestro(e.target, 'data-pest');
      if (b) elegirPestana(b.getAttribute('data-pest'));
    });
    $('pestanas').addEventListener('focus', function (e) {
      var l = document.querySelectorAll('#pestanas .pest');
      for (var i = 0; i < l.length; i++) clase(l[i], 'on', l[i] === e.target);
    }, true);
    on($('btnAceptar'), 'click', function () {
      datos.guardarPrefLocal('avisoAceptado', VERSION);
      datos.guardarPrefLocal('novedadesVistas', VERSION);   // instalación nueva: todo es nuevo, no hace falta la lista
      cerrar();
      if (!cfg().configured) abrirAsistente(); else empezar();
    });
    on($('btnAvisoSalir'), 'click', function () { datos.salir(); });
    on($('btnVerNovedades'), 'click', abrirNovedades);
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
      if (b) { elegirHoras(parseInt(b.getAttribute('data-horas'), 10)); dibujarGrafico(); }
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
    on($('ajViejo'), 'input', function () { E.ajViejoTocado = true; });
    on($('ajViejo'), 'change', function () { E.ajViejoTocado = true; });
    on($('btnGuardar'), 'click', guardarAjustes);
    on($('btnOlvidar'), 'click', olvidarCuenta);
    on($('ajHist'), 'click', function () {
      var si = !leerSwitch(this);
      ponerSwitch(this, si);
      datos.activarHistorial(si);          // al instante: apagar borra lo guardado
      textoHistorial();
      toast(si ? 'El historial se guardará en este equipo' : 'Historial apagado y borrado');
    });
    on($('btnBorrarHist'), 'click', function () {
      if (!E.borrarHistPend) {
        E.borrarHistPend = true;
        texto('btnBorrarHist', 'Pulsa otra vez para borrar');
        clearTimeout(E.tBorrarHist);
        E.tBorrarHist = setTimeout(function () { E.borrarHistPend = false; texto('btnBorrarHist', 'Borrar el historial guardado'); }, 6000);
        return;
      }
      clearTimeout(E.tBorrarHist);
      E.borrarHistPend = false;
      datos.borrarHistorial();
      texto('btnBorrarHist', 'Borrar el historial guardado');
      toast('Historial borrado');
    });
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
    on(window, 'resize', function () {
      ajustarEscala(); aplicarClasesCuerpo(); render();
      var v = arriba();                       // al girar, las vistas cambian de composición
      if (v === 'dlgDia') pintarDia(); else if (v === 'dlgNoche') pintarNoche(); else if (v === 'dlgSensor') pintarSensor();
    });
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
    if (E.velador) { e.preventDefault(); salirVelador(); if (!$('alerta').hidden) enfocar($('btnEntendido')); return; }   // cualquier tecla sale del velador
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
    if (dir && !arriba() && cuerpo.className.indexOf('con-pestanas') >= 0) {   // TV: pestañas
      var pest = $('pestanas'), enPest = !pest.hidden && pest.contains(document.activeElement);
      if (enPest) {
        e.preventDefault();
        if (dir === 'arr') cerrarPestanas();
        else { if (dir !== 'aba') moverPestana(dir === 'der' ? 1 : -1); plazoPestanas(); }
        return;
      }
      if (dir === 'aba' && $('alerta').hidden) {   // con una alerta en pantalla, el foco no se va de ella
        e.preventDefault();
        var antes = document.activeElement;
        // ▼ abre las pestañas, salvo que haya algo que pulsar más abajo (p. ej. los botones de una alerta)
        if (enfocables($('vista')).indexOf(antes) >= 0) { moverFoco('aba'); if (document.activeElement !== antes) return; }
        abrirPestanas();
        return;
      }
    }
    if (dir) {
      if (usaHorizontal && (dir === 'izq' || dir === 'der')) return;
      e.preventDefault();
      // Pantalla principal: las flechas recorren lo que se puede pulsar (menú, horas del gráfico…);
      // si el foco no está en nada de eso, primero va al menú.
      if (!arriba() && enfocables($('vista')).indexOf(document.activeElement) < 0) { enfocar($('btnMenu')); return; }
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
    setTimeout(avisarGestos, 2500);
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
    E.horas = horasGuardadas();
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
      if (datos.prefLocal('velador') === '1') entrarVelador();   // seguía en velador al cerrarse la app
      empezar();
      actualizarAlerta();
      if (E.plat.secretsLost || cfg().secretLost) abrir('dlgClave', $('btnIrAjustes'));
      else if (E.plat.pipCerrada) ofrecerSinMiniatura();
      avisarMiniApagada();
      avisarNovedades();
    }
  }

  iniciar();
})();
