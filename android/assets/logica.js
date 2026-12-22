/*
 * GlucoVista — lógica pura compartida (ES5). La usan:
 *   - la interfaz (WebView de Android 5.0 / Chromium 37 en adelante),
 *   - el generador de temas web/tools/generar_temas.js (Node) y
 *   - las pruebas tests/temas/probar.js (Node).
 * Contiene: color tonal (tono = L* de CIELAB, como el sistema HCT de Material You),
 * paletas, esquemas de color por estilo/modo/contraste/rango, generación de CSS
 * SIN variables (clases estáticas), unidades, modo automático y el código de tema.
 * Mismo algoritmo de tonos que Tonal.java (lo comprueban las pruebas).
 */
(function (raiz) {
  'use strict';

  // ===========================================================================
  // Color
  // ===========================================================================
  function hexARgb(h) {
    var m = /^#?([0-9a-fA-F]{6})$/.exec(h || '');
    return m ? parseInt(m[1], 16) : null;
  }
  function rgbAHex(n) {
    var s = n.toString(16).toUpperCase();
    while (s.length < 6) s = '0' + s;
    return '#' + s;
  }
  function lin(v) { return v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4); }
  function gam(v) { return v <= 0.0031308 ? v * 12.92 : 1.055 * Math.pow(v, 1 / 2.4) - 0.055; }
  function f(t) { return t > 216 / 24389 ? Math.pow(t, 1 / 3) : (24389 / 27 * t + 16) / 116; }
  function finv(t) { var t3 = t * t * t; return t3 > 216 / 24389 ? t3 : (116 * t - 16) / (24389 / 27); }

  function lab(rgb) {
    var r = lin(((rgb >> 16) & 255) / 255), g = lin(((rgb >> 8) & 255) / 255), b = lin((rgb & 255) / 255);
    var x = (0.4124564 * r + 0.3575761 * g + 0.1804375 * b) / 0.95047;
    var y = 0.2126729 * r + 0.7151522 * g + 0.0721750 * b;
    var z = (0.0193339 * r + 0.1191920 * g + 0.9503041 * b) / 1.08883;
    var fx = f(x), fy = f(y), fz = f(z);
    return [116 * fy - 16, 500 * (fx - fy), 200 * (fy - fz)];
  }
  function lch(rgb) {
    var l = lab(rgb);
    var h = Math.atan2(l[2], l[1]) * 180 / Math.PI;
    if (h < 0) h += 360;
    return [l[0], Math.sqrt(l[1] * l[1] + l[2] * l[2]), h];
  }
  function rgbLineal(L, C, h) {
    var a = C * Math.cos(h * Math.PI / 180), b = C * Math.sin(h * Math.PI / 180);
    var fy = (L + 16) / 116, fx = fy + a / 500, fz = fy - b / 200;
    var x = finv(fx) * 0.95047, y = finv(fy), z = finv(fz) * 1.08883;
    return [3.2404542 * x - 1.5371385 * y - 0.4985314 * z,
      -0.9692660 * x + 1.8760108 * y + 0.0415560 * z,
      0.0556434 * x - 0.2040259 * y + 1.0572252 * z];
  }
  function enGama(L, C, h) {
    var v = rgbLineal(L, C, h);
    for (var i = 0; i < 3; i++) if (v[i] < -0.0001 || v[i] > 1.0001) return false;
    return true;
  }
  function aRgb(L, C, h) {
    var v = rgbLineal(L, C, h), out = 0;
    for (var i = 0; i < 3; i++) {
      var n = Math.round(gam(Math.max(0, Math.min(1, v[i]))) * 255);
      out |= Math.max(0, Math.min(255, n)) << (16 - 8 * i);
    }
    return out;
  }
  function desdeLch(L, C, h) {
    if (enGama(L, C, h)) return aRgb(L, C, h);
    var lo = 0, hi = C, ok = aRgb(L, 0, h);
    for (var i = 0; i < 24; i++) {
      var mid = (lo + hi) / 2;
      if (enGama(L, mid, h)) { lo = mid; ok = aRgb(L, mid, h); } else hi = mid;
    }
    return ok;
  }
  /** Color con el matiz de la semilla, el tono (L*) pedido y como máximo el croma indicado. */
  function tono(semillaHex, t, cromaMax) {
    var p = lch(hexARgb(semillaHex));
    return rgbAHex(desdeLch(t, Math.min(p[1], cromaMax), p[2]));
  }
  function luminancia(hex) {
    var n = hexARgb(hex);
    return 0.2126 * lin(((n >> 16) & 255) / 255) + 0.7152 * lin(((n >> 8) & 255) / 255) + 0.0722 * lin((n & 255) / 255);
  }
  function contraste(a, b) {
    var la = luminancia(a), lb = luminancia(b);
    return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
  }
  /** Diferencia de color CIE76 (para avisar si dos rangos se parecen demasiado). */
  function deltaE(a, b) {
    var x = lab(hexARgb(a)), y = lab(hexARgb(b));
    return Math.sqrt(Math.pow(x[0] - y[0], 2) + Math.pow(x[1] - y[1], 2) + Math.pow(x[2] - y[2], 2));
  }

  // ===========================================================================
  // Paletas de rangos (orden: urgente baja, baja, en rango, alta, urgente alta)
  // ===========================================================================
  var ESTADOS = ['ub', 'b', 'ok', 'a', 'ua'];
  var NEUTRA = '#8C95A8';
  var PALETAS = {
    estandar: { codigo: 'E', nombre: 'Estándar', croma: 70, semillas: ['#FF4D6A', '#FF9F45', '#3DDC97', '#FFD84D', '#C48BFF'] },
    // Basada en Okabe-Ito (apta para deuteranopía, protanopía y tritanopía) + íconos en el chip
    daltonismo: { codigo: 'D', nombre: 'Daltonismo', croma: 70, semillas: ['#D55E00', '#E69F00', '#009E73', '#F0E442', '#CC79A7'] },
    pastel: { codigo: 'P', nombre: 'Pastel', croma: 30, semillas: ['#F28B9B', '#F6B98A', '#8FD9B6', '#F3E19A', '#C9B2F0'] }
  };
  var CROMA_PERSONALIZADA = 70;
  var MUESTRAS = ['#FF4D6A', '#D55E00', '#FF9F45', '#E69F00', '#FFD84D', '#F0E442', '#3DDC97', '#009E73',
    '#56B4E9', '#0072B2', '#C48BFF', '#CC79A7'];

  /** Semillas y croma de una apariencia (paleta predefinida o personalizada). */
  /** "#RRGGBB,..." (5 colores, se toleran espacios) -> lista canónica en mayúsculas, o null (igual que Java). */
  function normalizarColores(txt) {
    var lista = String(txt == null ? '' : txt).split(',');
    if (lista.length !== 5) return null;
    var out = [];
    for (var i = 0; i < 5; i++) {
      var x = lista[i].replace(/^\s+|\s+$/g, '');
      if (!/^#[0-9a-fA-F]{6}$/.test(x)) return null;
      out.push(rgbAHex(hexARgb(x)));     // reconstruido desde el número: nunca texto arbitrario
    }
    return out;
  }

  function semillasDe(ap) {
    if (ap.palette === 'personalizada') {
      var lista = normalizarColores(ap.customColors);
      if (lista) return { semillas: lista, croma: CROMA_PERSONALIZADA };
    }
    var p = PALETAS[ap.palette] || PALETAS.estandar;
    return { semillas: p.semillas, croma: p.croma };
  }

  // ===========================================================================
  // Esquemas
  // ===========================================================================
  /** Roles de acento (dependen del rango) para un modo y contraste. */
  function esquemaAcento(semilla, croma, oscuro, ac) {
    var c = croma, c2 = Math.min(croma, 20), cs = Math.min(croma, 6);
    var T = function (t, cm) { return tono(semilla, t, cm); };
    if (ac) {
      var fondo = oscuro ? '#000000' : '#FFFFFF', texto = oscuro ? '#FFFFFF' : '#000000';
      var acento = semilla === NEUTRA ? texto : T(oscuro ? 85 : 28, c);
      return {
        primary: acento, onPrimary: oscuro ? '#000000' : '#FFFFFF', pc: fondo, onPc: acento,
        heroBorde: acento, sc: fondo, onSc: texto, surf: fondo, scc: fondo, scHigh: fondo,
        tachado: texto, fijo: T(oscuro ? 80 : 35, c)
      };
    }
    if (oscuro) {
      return {
        primary: T(80, c), onPrimary: T(20, c), pc: T(30, c), onPc: T(92, c), heroBorde: T(30, c),
        sc: T(30, c2), onSc: T(90, c2), surf: T(6, cs), scc: T(12, cs), scHigh: T(17, cs),
        tachado: T(80, 8), fijo: T(72, c)
      };
    }
    return {
      primary: T(40, c), onPrimary: '#FFFFFF', pc: T(90, Math.min(c, 36)), onPc: T(10, c), heroBorde: T(90, Math.min(c, 36)),
      sc: T(90, Math.min(c, 16)), onSc: T(10, c2), surf: T(98, cs), scc: T(94, cs), scHigh: T(92, cs),
      tachado: T(35, 8), fijo: T(52, c)
    };
  }

  /** Roles neutros (no dependen del rango) por estilo, modo y contraste. */
  function esquemaNeutro(estilo, oscuro, ac) {
    if (ac) {
      var F = oscuro ? '#000000' : '#FFFFFF', X = oscuro ? '#FFFFFF' : '#000000';
      return {
        bg: F, card: F, dialog: F, seccion: F, campo: F, iconBtn: F, stat: F, tarjeta: F, chip: F,
        onSurface: X, onVariant: X, outline: X, outlineVariant: X, separador: X, banda: oscuro ? '#333333' : '#D6D6D6',
        inverse: X, inverseOn: F, segFondo: F, segSel: X, onSegSel: F, swOn: oscuro ? '#30D158' : '#1F7A33', swOff: F,
        errBg: F, errFg: X, okBg: F, okFg: X, infoBg: F, infoFg: X, foco: oscuro ? '#FFFF00' : '#0000EE', anillo: X
      };
    }
    if (estilo === 'ios') {
      if (oscuro) {
        return {
          bg: '#000000', card: '#1C1C1E', dialog: '#1C1C1E', seccion: '#2C2C2E', campo: '#2C2C2E', iconBtn: '#2C2C2E',
          stat: '#2C2C2E', tarjeta: '#2C2C2E', chip: '#2C2C2E', onSurface: '#FFFFFF', onVariant: '#AEAEB2',
          outline: '#8E8E93', outlineVariant: '#38383A', separador: '#48484A', banda: '#2C2C2E',
          inverse: '#E5E5EA', inverseOn: '#000000', segFondo: '#2E2E32', segSel: '#636366', onSegSel: '#FFFFFF',
          swOn: '#30D158', swOff: '#39393D', errBg: '#3A1210', errFg: '#FFB4AB', okBg: '#0D2E1A', okFg: '#A6F0BE',
          infoBg: '#0A2540', infoFg: '#B5D8FF', foco: '#FFFFFF', anillo: '#FFFFFF'
        };
      }
      return {
        bg: '#F2F2F7', card: '#FFFFFF', dialog: '#F2F2F7', seccion: '#FFFFFF', campo: '#FFFFFF', iconBtn: '#E5E5EA',
        stat: '#FFFFFF', tarjeta: '#FFFFFF', chip: '#E5E5EA', onSurface: '#000000', onVariant: '#5C5C61',
        outline: '#8A8A8E', outlineVariant: '#D1D1D6', separador: '#C6C6C8', banda: '#E5E5EA',
        inverse: '#1C1C1E', inverseOn: '#FFFFFF', segFondo: '#E3E3E8', segSel: '#FFFFFF', onSegSel: '#000000',
        swOn: '#34C759', swOff: '#E9E9EA', errBg: '#FFE5E3', errFg: '#8A1C12', okBg: '#DDF5E4', okFg: '#0B5323',
        infoBg: '#E1EEFF', infoFg: '#0A3D7A', foco: '#000000', anillo: '#000000'
      };
    }
    var N = function (t, c) { return tono(NEUTRA, t, c); };
    if (oscuro) {
      return {
        bg: N(6, 4), card: N(12, 4), dialog: N(17, 4), seccion: N(12, 4), campo: N(17, 4), iconBtn: N(17, 4),
        stat: N(22, 4), tarjeta: N(10, 4), chip: N(22, 4), onSurface: N(90, 4), onVariant: N(80, 8),
        outline: N(60, 8), outlineVariant: N(30, 8), separador: N(30, 8), banda: N(22, 4),
        inverse: N(90, 4), inverseOn: N(20, 4), segFondo: N(17, 4), segSel: N(30, 8), onSegSel: N(90, 4),
        swOn: N(80, 8), swOff: N(22, 4), errBg: '#601410', errFg: '#F9DEDC', okBg: '#0F3D2A', okFg: '#B8F2D3',
        infoBg: '#0B3550', infoFg: '#CFE6FF', foco: '#FFFFFF', anillo: '#FFFFFF'
      };
    }
    return {
      bg: N(98, 4), card: N(94, 4), dialog: N(92, 4), seccion: N(94, 4), campo: N(96, 4), iconBtn: N(90, 4),
      stat: N(90, 4), tarjeta: N(96, 4), chip: N(90, 4), onSurface: N(10, 4), onVariant: N(30, 8),
      outline: N(50, 8), outlineVariant: N(80, 8), separador: N(80, 8), banda: N(90, 4),
      inverse: N(20, 4), inverseOn: N(95, 4), segFondo: N(92, 4), segSel: N(80, 8), onSegSel: N(10, 4),
      swOn: N(40, 8), swOff: N(90, 4), errBg: '#FFDAD6', errFg: '#410002', okBg: '#C8F2DC', okFg: '#002114',
      infoBg: '#D1E4FF', infoFg: '#001D36', foco: '#000000', anillo: '#000000'
    };
  }

  // Pares de texto/fondo que deben cumplir contraste (las pruebas recorren todas las combinaciones).
  function paresContraste(estilo, n, a) {
    var p = [
      ['valor (héroe)', estilo === 'ios' && n.card !== n.bg ? a.primary : a.onPc, estilo === 'ios' ? n.card : a.pc],
      ['texto', n.onSurface, n.bg], ['texto en diálogo', n.onSurface, n.dialog],
      ['texto secundario', n.onVariant, n.dialog], ['texto secundario en tarjeta', n.onVariant, n.card],
      ['chip de rango', a.onPrimary, a.primary], ['letrero', n.inverseOn, n.inverse],
      ['botón de texto', a.primary, n.dialog], ['error', n.errFg, n.errBg], ['éxito', n.okFg, n.okBg], ['info', n.infoFg, n.infoBg]
    ];
    // Aviso de alerta: fondo = color fijo del rango; texto negro (blanco solo en alto contraste claro)
    var oscuro = luminancia(n.bg) < 0.2, acClaro = n.bg === '#FFFFFF' && n.onSurface === '#000000';
    p.push(['texto de la alerta', acClaro ? '#FFFFFF' : '#000000', a.fijo]);
    if (estilo !== 'ios') p.push(['chip tonal', a.onSc, a.sc]);
    else p.push(['chip neutro', n.onSurface, n.chip]);
    return p;
  }

  // ===========================================================================
  // CSS (reglas estáticas; nada de var())
  // ===========================================================================
  var SEL_FOCO = ['button:focus', 'input:focus', 'select:focus'];

  // [selector relativo, propiedad, rol]   ('' = el propio <body>)
  var REGLAS_NEUTRAS = [
    ['', 'background-color', 'bg'], ['', 'color', 'onSurface'],
    ['.card', 'background-color', 'card'], ['.card-tit', 'color', 'onVariant'],
    ['.dialogo', 'background-color', 'dialog'], ['.dialogo', 'color', 'onSurface'],
    ['.seccion', 'background-color', 'seccion'], ['.icon-btn', 'background-color', 'iconBtn'], ['.icon-btn', 'color', 'onSurface'],
    ['.asa', 'background-color', 'outline'], ['.tenue', 'color', 'onVariant'], ['.supporting', 'color', 'onVariant'],
    ['.chip-outline', 'border-color', 'outline'], ['.chip-outline', 'color', 'onVariant'],
    ['.seg', 'border-color', 'outline'], ['.seg', 'color', 'onSurface'],
    ['.campo input', 'border-color', 'outline'], ['.campo select', 'border-color', 'outline'],
    ['.campo input', 'background-color', 'campo'], ['.campo select', 'background-color', 'campo'], ['.campo-et', 'background-color', 'campo'],
    ['.campo input', 'color', 'onSurface'], ['.campo select', 'color', 'onSurface'], ['.campo-et', 'color', 'onVariant'],
    ['.sw-pista', 'background-color', 'swOff'], ['.sw-pista', 'border-color', 'outline'], ['.sw-bola', 'background-color', 'outline'],
    ['.item', 'color', 'onSurface'], ['.item-ico', 'color', 'onVariant'], ['.item', 'border-color', 'separador'],
    ['.toast', 'background-color', 'inverse'], ['.toast', 'color', 'inverseOn'],
    ['.viejo-banner', 'background-color', 'inverse'], ['.viejo-banner', 'color', 'inverseOn'],
    ['.stat', 'background-color', 'stat'], ['.paso', 'background-color', 'outlineVariant'],
    ['.tarjeta', 'border-color', 'outlineVariant'], ['.tarjeta', 'background-color', 'tarjeta'],
    ['.graf-rejilla', 'stroke', 'outlineVariant'], ['.graf-eje', 'fill', 'onVariant'], ['.graf-linea', 'stroke', 'onVariant'],
    ['.gauge-et', 'fill', 'onVariant'], ['.gauge-marca', 'fill', 'onSurface'], ['.gauge-marca', 'stroke', 'card'],
    ['.spark-banda', 'fill', 'banda'], ['.deslizador', 'background-color', 'outlineVariant'],
    ['.resultado.error', 'background-color', 'errBg'], ['.resultado.error', 'color', 'errFg'],
    ['.resultado.ok', 'background-color', 'okBg'], ['.resultado.ok', 'color', 'okFg'],
    ['.resultado.info', 'background-color', 'infoBg'], ['.resultado.info', 'color', 'infoFg'],
    ['.muestra.on', 'border-color', 'onSurface'], ['.preset', 'border-color', 'outlineVariant'],
    ['.alerta-neutra', 'background-color', 'inverse'], ['.alerta-neutra', 'color', 'inverseOn']
  ];
  // Solo estilo iPhone (con .e-ios para ganar especificidad)
  var REGLAS_IOS = [
    ['.hero', 'background-color', 'card'], ['.chip-tonal', 'background-color', 'chip'], ['.chip-tonal', 'color', 'onSurface'],
    ['.btn-tonal', 'background-color', 'chip'], ['.btn-tonal', 'color', 'onSurface'],
    ['.segmentado', 'background-color', 'segFondo'], ['.seg.on', 'background-color', 'segSel'], ['.seg.on', 'color', 'onSegSel'],
    ['.sw.on .sw-pista', 'background-color', 'swOn'], ['.sw.on .sw-pista', 'border-color', 'swOn'], ['.seccion-tit', 'color', 'onVariant']
  ];
  // [alcance ('' ambos, 'm' Material, 'i' iPhone), selector, propiedad, rol]
  var REGLAS_ACENTO = [
    ['m', '.hero', 'background-color', 'pc'], ['m', '.hero', 'color', 'onPc'], ['i', '.hero', 'color', 'primary'],
    ['', '.hero', 'border-color', 'heroBorde'], ['', '.tachado', 'background-color', 'tachado'],
    ['', '.chip-rango', 'background-color', 'primary'], ['', '.chip-rango', 'color', 'onPrimary'],
    ['m', '.chip-tonal', 'background-color', 'sc'], ['m', '.chip-tonal', 'color', 'onSc'],
    ['', '.btn-filled', 'background-color', 'primary'], ['', '.btn-filled', 'color', 'onPrimary'],
    ['m', '.btn-tonal', 'background-color', 'sc'], ['m', '.btn-tonal', 'color', 'onSc'],
    ['', '.btn-outlined', 'color', 'primary'], ['', '.btn-text', 'color', 'primary'], ['', '.desl-valor', 'color', 'primary'],
    ['m', '.seccion-tit', 'color', 'primary'], ['', '.marca-txt', 'color', 'primary'], ['', '.tarjeta-ico', 'color', 'primary'],
    ['', '.item-check', 'color', 'primary'], ['', '.paso.on', 'background-color', 'primary'],
    ['m', '.seg.on', 'background-color', 'sc'], ['m', '.seg.on', 'color', 'onSc'],
    ['m', '.sw.on .sw-pista', 'background-color', 'primary'], ['m', '.sw.on .sw-pista', 'border-color', 'primary'],
    ['m', '.sw.on .sw-bola', 'background-color', 'onPrimary'],
    ['', '.campo input:focus', 'border-color', 'primary'], ['', '.campo select:focus', 'border-color', 'primary'],
    ['', '.spark-curva', 'stroke', 'primary'], ['', '.acento', 'color', 'primary'], ['', '.deslizador::-webkit-slider-thumb', 'background-color', 'primary'],
    ['m', '', 'background-color', 'surf'], ['m', '.card', 'background-color', 'scc'], ['m', '.seccion', 'background-color', 'scc'],
    ['m', '.dialogo', 'background-color', 'scHigh'], ['m', '.gauge-marca', 'stroke', 'scc']
  ];

  /** Agrupa selectores que comparten la misma declaración (CSS más corto). */
  function emitir(pares) {
    var orden = [], mapa = {};
    for (var i = 0; i < pares.length; i++) {
      var dec = pares[i][1];
      if (!mapa[dec]) { mapa[dec] = []; orden.push(dec); }
      mapa[dec].push(pares[i][0]);
    }
    var out = '';
    for (var j = 0; j < orden.length; j++) out += mapa[orden[j]].join(',') + '{' + orden[j] + '}\n';
    return out;
  }
  function selector(pref, rel) { return rel ? pref + ' ' + rel : pref; }

  function cssNeutro(estilo, oscuro, ac) {
    var n = esquemaNeutro(estilo, oscuro, ac), pref = 'body.' + claseNeutra(estilo, oscuro, ac), pares = [], i;
    for (i = 0; i < REGLAS_NEUTRAS.length; i++) {
      var r = REGLAS_NEUTRAS[i];
      pares.push([selector(pref, r[0]), r[1] + ':' + n[r[2]]]);
    }
    if (estilo === 'ios' && !ac) {
      for (i = 0; i < REGLAS_IOS.length; i++) {
        var q = REGLAS_IOS[i];
        pares.push([selector('body.e-ios.' + claseNeutra(estilo, oscuro, ac), q[0]), q[1] + ':' + n[q[2]]]);
      }
    }
    var flecha = 'url("data:image/svg+xml;charset=utf8,%3Csvg xmlns=\'http://www.w3.org/2000/svg\' viewBox=\'0 0 24 24\'%3E%3Cpath d=\'M7 10l5 5 5-5\' fill=\'none\' stroke=\'%23' +
      n.onVariant.substring(1) + '\' stroke-width=\'2\'/%3E%3C/svg%3E")';
    pares.push([pref + ' .campo select', 'background-image:' + flecha]);
    var foco = [];
    for (i = 0; i < SEL_FOCO.length; i++) foco.push(pref + ':not(.puntero) ' + SEL_FOCO[i]);
    pares.push([foco.join(','), 'outline:' + (ac ? 4 : 3) + 'px solid ' + n.anillo]);
    return emitir(pares);
  }

  function cssAcento(clase, semilla, croma, oscuro, ac) {
    var a = esquemaAcento(semilla, croma, oscuro, ac), pares = [], i;
    for (i = 0; i < REGLAS_ACENTO.length; i++) {
      var r = REGLAS_ACENTO[i];
      if (ac && r[0] === 'm' && (r[2] === 'background-color' && (r[3] === 'surf' || r[3] === 'scc' || r[3] === 'scHigh'))) continue;
      var pref = r[0] === 'm' ? 'body.e-material.' + clase : r[0] === 'i' ? 'body.e-ios.' + clase : 'body.' + clase;
      pares.push([selector(pref, r[1]), r[2] + ':' + a[r[3]]]);
    }
    pares.push(['body.' + clase + ' .deslizador', 'background-image:linear-gradient(' + a.primary + ',' + a.primary + ')']);
    var foco = [];
    for (i = 0; i < SEL_FOCO.length; i++) foco.push('body.' + clase + ':not(.puntero) ' + SEL_FOCO[i]);
    pares.push([foco.join(','), 'box-shadow:0 0 0 ' + (ac ? 12 : 9) + 'px ' + a.primary]);
    return emitir(pares);
  }

  /** Colores fijos de cada rango (indicador, gráfico, muestras) para una paleta/modo/contraste. */
  function cssFijos(clase, semillas, croma, oscuro, ac) {
    var pares = [];
    for (var i = 0; i < 5; i++) {
      var c = esquemaAcento(semillas[i], croma, oscuro, ac).fijo;
      pares.push(['body.' + clase + ' .r-' + ESTADOS[i], 'fill:' + c + ';stroke:' + c]);
      pares.push(['body.' + clase + ' .fondo-' + ESTADOS[i], 'background-color:' + c]);
    }
    return emitir(pares);
  }

  function letraModo(oscuro, ac) { return (oscuro ? 'o' : 'c') + (ac ? '1' : '0'); }
  function claseNeutra(estilo, oscuro, ac) { return 'n' + (estilo === 'ios' ? 'I' : 'M') + letraModo(oscuro, ac); }
  /** Clase de acento: t + paleta (E/D/P/X) + modo + contraste + rango. El dato viejo es neutro: tV.. */
  function claseAcento(codigoPaleta, oscuro, ac, estado) {
    if (estado === 'viejo') return 'tV' + letraModo(oscuro, ac);
    return 't' + codigoPaleta + letraModo(oscuro, ac) + estado;
  }
  function claseFijos(codigoPaleta, oscuro, ac) { return 'f' + codigoPaleta + letraModo(oscuro, ac); }

  /** CSS de una paleta completa (5 rangos) en un modo y contraste. */
  function cssPaleta(codigo, semillas, croma, oscuro, ac) {
    var css = '';
    for (var i = 0; i < 5; i++) css += cssAcento(claseAcento(codigo, oscuro, ac, ESTADOS[i]), semillas[i], croma, oscuro, ac);
    return css + cssFijos(claseFijos(codigo, oscuro, ac), semillas, croma, oscuro, ac);
  }

  /** CSS del dato viejo (neutro, igual para todas las paletas). */
  function cssViejo(oscuro, ac) {
    var clase = claseAcento('', oscuro, ac, 'viejo');
    var css = cssAcento(clase, NEUTRA, 4, oscuro, ac);
    var gris = esquemaAcento(NEUTRA, 4, oscuro, ac).fijo, sels = [];
    for (var i = 0; i < 5; i++) sels.push('body.' + clase + ' .gauge .r-' + ESTADOS[i]);
    return css + sels.join(',') + '{fill:' + gris + ';stroke:' + gris + '}\n';
  }

  // ===========================================================================
  // Unidades (internamente siempre mg/dL)
  // ===========================================================================
  var MGDL_POR_MMOL = 18.0182;
  function aMmol(mg) { return Math.round(mg / MGDL_POR_MMOL * 10) / 10; }
  function deMmol(mmol) { return Math.round(mmol * MGDL_POR_MMOL); }
  /** Texto del valor: "112" o "6,2" (coma decimal, español de Chile). */
  function textoValor(mg, unidad) {
    if (mg == null) return unidad === 'mmol' ? '-,-' : '---';
    if (unidad !== 'mmol') return String(Math.round(mg));
    return aMmol(mg).toFixed(1).replace('.', ',');
  }
  function nombreUnidad(unidad) { return unidad === 'mmol' ? 'mmol/L' : 'mg/dL'; }
  /**
   * Convierte el valor de un deslizador (en la unidad mostrada) a mg/dL. Si no se movió
   * (sigue mostrando lo mismo que el valor original), conserva el original exacto.
   */
  function rangoAMgdl(valorMostrado, unidad, originalMg) {
    if (unidad !== 'mmol') return Math.round(valorMostrado);
    if (originalMg != null && aMmol(originalMg) === Math.round(valorMostrado * 10) / 10) return originalMg;
    return deMmol(valorMostrado);
  }

  // ===========================================================================
  // Modo automático
  // ===========================================================================
  function minutosDe(s, porDefecto) {
    var m = /^(\d{1,2}):(\d{2})$/.exec(s || '');
    return m ? parseInt(m[1], 10) * 60 + parseInt(m[2], 10) : porDefecto;
  }
  /**
   * ¿Tema oscuro? Automático: en Android 10+ (API 29) sigue al sistema; en Android ≤ 9 o en
   * navegador, por horario (claro entre desde y hasta, por defecto 07:00–20:00).
   */
  function esOscuro(modo, sdk, sistemaOscuro, minutoDelDia, claroDesde, claroHasta) {
    if (modo === 'oscuro') return true;
    if (modo === 'claro') return false;
    if (sdk >= 29 && (sistemaOscuro === true || sistemaOscuro === false)) return sistemaOscuro;
    var a = minutosDe(claroDesde, 7 * 60), b = minutosDe(claroHasta, 20 * 60);
    var claro = a <= b ? (minutoDelDia >= a && minutoDelDia < b) : (minutoDelDia >= a || minutoDelDia < b);
    return !claro;
  }

  // ===========================================================================
  // Código de tema (exportar / importar)
  //   GV1-<estilo M|I><modo O|C|A><paleta E|D|P|X><contraste 0|1><tamaño A|G|E><unidad G|M>[-<5 colores hex>]-<control>
  // ===========================================================================
  var COD = {
    style: { material: 'M', ios: 'I', aurora: 'R', instrumento: 'N', capas: 'K', curva: 'V', brisa: 'B' }, appearanceMode: { oscuro: 'O', claro: 'C', auto: 'A' },
    palette: { estandar: 'E', daltonismo: 'D', pastel: 'P', personalizada: 'X' },
    highContrast: { 'false': '0', 'true': '1' }, numberSize: { auto: 'A', grande: 'G', enorme: 'E' }, units: { mgdl: 'G', mmol: 'M' }
  };
  var ORDEN_COD = ['style', 'appearanceMode', 'palette', 'highContrast', 'numberSize', 'units'];
  function control(s) {
    var suma = 0;
    for (var i = 0; i < s.length; i++) suma = (suma * 31 + s.charCodeAt(i)) % 1296;
    var t = suma.toString(36).toUpperCase();
    return t.length < 2 ? '0' + t : t;
  }
  function exportarTema(ap) {
    var s = '';
    for (var i = 0; i < ORDEN_COD.length; i++) {
      var k = ORDEN_COD[i], v = COD[k][String(ap[k])];
      s += v || COD[k][Object.keys(COD[k])[0]];
    }
    var cuerpo = 'GV1-' + s;
    if (ap.palette === 'personalizada') cuerpo += '-' + semillasDe(ap).semillas.join('').replace(/#/g, '');
    return cuerpo + '-' + control(cuerpo);
  }
  function importarTema(codigo) {
    var c = String(codigo || '').replace(/\s+/g, '').toUpperCase();
    var m = /^GV1-([MIRNKVB])([OCA])([EDPX])([01])([AGE])([GM])(?:-([0-9A-F]{30}))?-([0-9A-Z]{2})$/.exec(c);
    if (!m) return { ok: false, error: 'El código no tiene el formato de un tema de GlucoVista (GV1-…).' };
    var cuerpo = c.substring(0, c.length - 3);
    if (control(cuerpo) !== m[8]) return { ok: false, error: 'El código está incompleto o tiene un error de tipeo (no coincide el control).' };
    if ((m[3] === 'X') !== !!m[7]) return { ok: false, error: 'El código de una paleta personalizada debe traer sus 5 colores.' };
    var ap = {}, letras = [m[1], m[2], m[3], m[4], m[5], m[6]];
    for (var i = 0; i < ORDEN_COD.length; i++) {
      var k = ORDEN_COD[i], mapa = COD[k];
      for (var nombre in mapa) if (mapa.hasOwnProperty(nombre) && mapa[nombre] === letras[i]) ap[k] = nombre;
    }
    ap.highContrast = ap.highContrast === 'true';
    if (m[7]) {
      var cols = [];
      for (var j = 0; j < 5; j++) cols.push('#' + m[7].substring(j * 6, j * 6 + 6));
      ap.customColors = cols.join(',');
    }
    return { ok: true, apariencia: ap };
  }

  // ===========================================================================
  // Temas predefinidos (un toque)
  // ===========================================================================
  // ===========================================================================
  // Ventana flotante (igual que VentanaFlotante.java y GlucoseView.java)
  // ===========================================================================
  var VF = {
    TAMANOS: ['pequeno', 'mediano', 'grande'], ESCALA: [0.8, 1.0, 1.3],
    POSICIONES: ['ar-izq', 'ar-cen', 'ar-der', 'ab-izq', 'ab-cen', 'ab-der'], POSICION_DEF: 'ar-izq', DESPL_MAX: 250, OPACIDAD_MIN: 40, OPACIDAD_MAX: 100, OPACIDAD_DEF: 72,
    ALTO: 56, VALOR: 38, TEXTO: 11.5, PAD_IZQ: 8, BARRA: 3, BARRA_NUM: 8, NUM_FLECHA: 4, FLECHA: 0.80,
    FLECHA_COL: 9, PAD_DER: 12, RADIO: 16, INTERLINEA: 1.35,
    OSC: [8, 88, 74, 96, 86, 72, 76], CLA: [98, 32, 40, 10, 24, 52, 46]
  };
  var NOMBRES_VF = ['Urgente baja', 'Baja', 'En rango', 'Alta', 'Urgente alta'];

  function escalaVentana(tamano) {
    var i = VF.TAMANOS.indexOf(tamano);
    return VF.ESCALA[i < 0 ? 1 : i];
  }
  function opacidadVentana(p) {
    p = parseInt(p, 10);
    if (isNaN(p)) p = VF.OPACIDAD_DEF;
    return Math.max(VF.OPACIDAD_MIN, Math.min(VF.OPACIDAD_MAX, p));
  }
  function alfaHex(a) { var h = a.toString(16).toUpperCase(); return h.length < 2 ? '0' + h : h; }

  /** Colores de la ventana flotante. Los translúcidos van como #AARRGGBB (formato de Android). */
  function coloresVentana(estado, ap, oscuro, alerta) {
    var sem = semillasDe(ap), viejo = estado === 5;
    var seed = viejo ? NEUTRA : sem.semillas[estado], c = viejo ? 4 : sem.croma;
    if (ap.highContrast) {
      var fondo = oscuro ? '#000000' : '#FFFFFF', texto = oscuro ? '#FFFFFF' : '#000000';
      var ac = viejo ? texto : tono(seed, oscuro ? 85 : 28, c);
      return { fondo: '#FF' + fondo.substring(1), vidrio: fondo, sombra: fondo, valor: ac, texto: texto, texto2: texto,
        acento: ac, borde: '#FF' + ac.substring(1), bordeDp: 3, bordePunteado: viejo, alfa: 255 };
    }
    var t = oscuro ? VF.OSC : VF.CLA, vidrio = tono(seed, t[0], 4);
    var a = Math.round(opacidadVentana(ap.floatOpacity) * 255 / 100), borde = tono(seed, t[5], c);
    return {
      fondo: '#' + alfaHex(a) + vidrio.substring(1), vidrio: vidrio, sombra: vidrio, alfa: a,
      valor: viejo ? tono(seed, t[2], 4) : tono(seed, t[1], c),
      texto: tono(seed, t[3], 4), texto2: tono(seed, t[4], 4),
      borde: (alerta ? '#FF' : '#80') + borde.substring(1), bordeDp: alerta ? 2 : 1.25, bordePunteado: false,
      acento: tono(seed, t[6], c)
    };
  }

  /** #AARRGGBB (o #RRGGBB) sobre un fondo opaco, mezclado en sRGB como Android. */
  function componer(argb, debajo) {
    var a = argb.length === 9 ? parseInt(argb.substring(1, 3), 16) / 255 : 1;
    var c = hexARgb(argb.length === 9 ? '#' + argb.substring(3) : argb), d = hexARgb(debajo);
    var r = Math.round(a * ((c >> 16) & 255) + (1 - a) * ((d >> 16) & 255));
    var g = Math.round(a * ((c >> 8) & 255) + (1 - a) * ((d >> 8) & 255));
    var b = Math.round(a * (c & 255) + (1 - a) * (d & 255));
    return rgbAHex((r << 16) | (g << 8) | b);
  }
  function contrastePeor(texto, fondoArgb) {
    return Math.min(contraste(texto, componer(fondoArgb, '#FFFFFF')), contraste(texto, componer(fondoArgb, '#000000')));
  }

  /** Margen respecto del borde en px: {x, y} (zona segura en TV). */
  function margenesVentana(anchoPx, altoPx, densidad, tv, posicion) {
    var abajo = String(posicion || '').indexOf('ab') === 0;
    if (tv) return { x: Math.round(anchoPx * 0.035), y: Math.round(altoPx * 0.04) };
    return { x: Math.max(Math.round(8 * densidad), Math.round(anchoPx * 0.03)),
      y: Math.max(Math.round(24 * densidad), Math.round(altoPx * (abajo ? 0.06 : 0.04))) };
  }

  /** Desplazamiento automático (zona segura) en milésimas: {x, y}. */
  function desplAuto(tv, pos) {
    if (tv) return { x: 35, y: 40 };
    return { x: 30, y: String(pos || '').indexOf('ab') === 0 ? 60 : 40 };
  }

  /** Igual que VentanaFlotante.colocar + rectangulo: rectángulo {l, t, r, b} siempre dentro de la pantalla. */
  function colocarVentana(W, H, w, h, densidad, tv, pos, dx, dy) {
    var auto = margenesVentana(W, H, densidad, tv, pos);
    var x = dx == null || dx < 0 ? auto.x : Math.round(W * Math.min(VF.DESPL_MAX, dx) / 1000);
    var y = dy == null || dy < 0 ? auto.y : Math.round(H * Math.min(VF.DESPL_MAX, dy) / 1000);
    pos = String(pos || VF.POSICION_DEF);
    var hz = /izq$/.test(pos) ? 0 : (/cen$/.test(pos) ? 1 : 2), vt = pos.indexOf('ab') === 0 ? 1 : 0;
    if (hz === 1) x = 0;
    x = Math.max(0, Math.min(x, Math.max(0, W - w)));
    y = Math.max(0, Math.min(y, Math.max(0, H - h)));
    var l = hz === 0 ? x : (hz === 1 ? Math.floor((W - w) / 2) : W - w - x), t = vt === 0 ? y : H - h - y;
    return { l: l, t: t, r: l + w, b: t + h, x: x, y: y };
  }

  function edadVentana(m) {
    if (m == null) return 'hora desconocida';
    if (m <= 0) return 'ahora';
    if (m < 60) return 'hace ' + m + ' min';
    var h = Math.floor(m / 60), r = m % 60;
    if (h >= 48) return 'hace ' + Math.floor(h / 24) + ' días';
    return 'hace ' + h + ' h' + (r > 0 ? ' ' + r + ' min' : '');
  }
  function lineasVentana(o) {
    if (o.mg == null) return ['Sin datos', 'leyendo…'];
    if (o.estado === 5) return ['Sin datos', edadVentana(o.edad)];
    return [NOMBRES_VF[o.estado], edadVentana(o.edad)];
  }

  function fuente(x, peso, px, familia, estirada) {
    var antes = x.font;
    if (estirada) {
      x.font = peso + ' condensed ' + px + 'px ' + familia;
      if (x.font !== antes) return;
    }
    x.font = peso + ' ' + px + 'px ' + familia;
  }

  function flechaVentana(x, cx, cy, len, deg, extra) {
    var a = deg * Math.PI / 180, dx = Math.cos(a), dy = -Math.sin(a);
    var tipX = cx + dx * len / 2, tipY = cy + dy * len / 2, tailX = cx - dx * len / 2, tailY = cy - dy * len / 2;
    var head = len * 0.48, bx = tipX - dx * head, by = tipY - dy * head, px = -dy, py = dx, w = len * 0.36;
    x.lineCap = 'round'; x.lineJoin = 'round';
    x.lineWidth = len * 0.24 + extra * 2;
    x.beginPath(); x.moveTo(tailX, tailY); x.lineTo(bx + dx * len * 0.05, by + dy * len * 0.05); x.stroke();
    x.beginPath(); x.moveTo(tipX, tipY); x.lineTo(bx + px * w, by + py * w); x.lineTo(bx - px * w, by - py * w); x.closePath();
    x['fill']();   // canvas (no Array.fill)
    if (extra > 0) { x.lineWidth = extra * 2; x.stroke(); }
  }

  /**
   * Dibuja la ventana flotante en un canvas (vista previa y renders de prueba), ajustando el
   * tamaño del canvas al contenido. o: {estado 0..5, mg, trend, edad, ap, oscuro, alerta, dp}.
   * Devuelve {w, h} en px.
   */
  function dibujarVentana(cv, o) {
    var x = cv.getContext('2d'), ap = o.ap, dp = o.dp || 1, e = escalaVentana(ap.floatSize) * dp;
    var k = coloresVentana(o.estado, ap, o.oscuro, !!o.alerta), viejo = o.estado === 5;
    var FAM_N = '"sans-serif-condensed", "Roboto Condensed", Roboto, sans-serif', FAM_T = '"sans-serif-medium", Roboto, sans-serif';
    var val = textoValor(o.mg, ap.units), ln = lineasVentana(o), flecha = !viejo && o.mg != null && o.trend != null;
    fuente(x, 'bold', VF.VALOR * e, FAM_N, true);
    var vw = x.measureText(val).width, cif = VF.VALOR * e * 0.71;
    fuente(x, '500', VF.TEXTO * e, FAM_T, false);
    var col = Math.max(x.measureText(ln[0]).width, x.measureText(ln[1]).width);
    var W = (VF.PAD_IZQ + VF.BARRA + VF.BARRA_NUM) * e + vw + (flecha ? VF.NUM_FLECHA * e + cif * VF.FLECHA : 0) + VF.FLECHA_COL * e + col + VF.PAD_DER * e;
    var H = Math.round(VF.ALTO * e);
    W = Math.ceil(W);
    cv.width = W; cv.height = H;
    x = cv.getContext('2d');
    function redondeado(a, b, w, h, r) {
      x.beginPath(); x.moveTo(a + r, b); x.arcTo(a + w, b, a + w, b + h, r); x.arcTo(a + w, b + h, a, b + h, r);
      x.arcTo(a, b + h, a, b, r); x.arcTo(a, b, a + w, b, r); x.closePath();
    }
    function rgba(argb) {
      if (argb.length !== 9) return argb;
      var c = hexARgb('#' + argb.substring(3));
      return 'rgba(' + ((c >> 16) & 255) + ',' + ((c >> 8) & 255) + ',' + (c & 255) + ',' + (parseInt(argb.substring(1, 3), 16) / 255).toFixed(3) + ')';
    }
    var rad = VF.RADIO * e;
    redondeado(0, 0, W, H, rad); x.fillStyle = rgba(k.fondo); x['fill']();   // canvas (no Array.fill)
    var bw = k.bordeDp * dp;
    x.lineWidth = bw; x.strokeStyle = rgba(k.borde);
    if (k.bordePunteado && x.setLineDash) x.setLineDash([6 * dp, 4 * dp]);
    redondeado(bw / 2, bw / 2, W - bw, H - bw, rad - bw / 2); x.stroke();
    if (x.setLineDash) x.setLineDash([]);
    var px = VF.PAD_IZQ * e, bx = VF.BARRA * e;
    x.fillStyle = k.acento; redondeado(px, H * 0.24, bx, H * 0.52, bx / 2); x['fill']();   // canvas (no Array.fill)
    px += bx + VF.BARRA_NUM * e;
    var centro = H / 2, sombra = 3 * e;
    x.shadowColor = k.sombra; x.shadowBlur = sombra * 2; x.shadowOffsetY = 0.5 * e;
    fuente(x, 'bold', VF.VALOR * e, FAM_N, true);
    x.fillStyle = k.valor; x.textBaseline = 'alphabetic';
    // Con poca opacidad la sombra se refuerza (doble pasada): el texto se sigue leyendo sobre imágenes claras.
    var pasadas = (!ap.highContrast && opacidadVentana(ap.floatOpacity) < 70) ? 2 : 1, pi;
    for (pi = 0; pi < pasadas; pi++) x.fillText(val, px, centro + cif / 2);
    x.shadowColor = 'rgba(0,0,0,0)';
    if (viejo && o.mg != null) {
      var t = (ap.highContrast ? 4 : 3) * e;
      x.fillStyle = k.texto2; redondeado(px - 2 * e, centro - t / 2, vw + 4 * e, t, t / 2); x['fill']();   // canvas (no Array.fill)
    }
    px += vw;
    if (flecha) {
      var largo = cif * VF.FLECHA, tr = o.trend, cx;
      px += VF.NUM_FLECHA * e; cx = px + largo / 2;
      var cs = (tr === 3 || tr === -3) ? [cx - largo * 0.24, cx + largo * 0.24] : [cx];
      var deg = (tr === 3 || tr === -3) ? (tr > 0 ? 90 : -90) : [-90, -45, 0, 45, 90][Math.max(-2, Math.min(2, tr)) + 2];
      var L2 = (tr === 3 || tr === -3) ? largo * 0.95 : largo, i;
      var h = hexARgb(k.sombra);
      x.fillStyle = x.strokeStyle = 'rgba(' + ((h >> 16) & 255) + ',' + ((h >> 8) & 255) + ',' + (h & 255) + ',0.55)';
      for (i = 0; i < cs.length; i++) flechaVentana(x, cs[i], centro, L2, deg, largo * 0.10);
      x.fillStyle = x.strokeStyle = k.valor;
      for (i = 0; i < cs.length; i++) flechaVentana(x, cs[i], centro, L2, deg, 0);
      px += largo;
    }
    px += VF.FLECHA_COL * e;
    var ts = VF.TEXTO * e, salto = ts * VF.INTERLINEA, y1 = centro - salto / 2 + ts * 0.72 / 2;
    x.shadowColor = k.sombra; x.shadowBlur = sombra * 1.6; x.shadowOffsetY = 0.5 * e;
    fuente(x, '500', ts, FAM_T, false);
    for (pi = 0; pi < pasadas; pi++) {
      x.fillStyle = k.texto; x.fillText(ln[0], px, y1);
      x.fillStyle = k.texto2; x.fillText(ln[1], px, y1 + salto);
    }
    x.shadowColor = 'rgba(0,0,0,0)';
    return { w: W, h: H };
  }

  var PRESETS = [
    { id: 'noche', nombre: 'Noche Material', ap: { style: 'material', appearanceMode: 'oscuro', palette: 'estandar', highContrast: false } },
    { id: 'dia', nombre: 'Día Material', ap: { style: 'material', appearanceMode: 'claro', palette: 'estandar', highContrast: false } },
    { id: 'iosOscuro', nombre: 'iPhone oscuro', ap: { style: 'ios', appearanceMode: 'oscuro', palette: 'estandar', highContrast: false } },
    { id: 'iosClaro', nombre: 'iPhone claro', ap: { style: 'ios', appearanceMode: 'claro', palette: 'estandar', highContrast: false } },
    { id: 'contraste', nombre: 'Alto contraste', ap: { style: 'material', appearanceMode: 'oscuro', palette: 'estandar', highContrast: true, numberSize: 'grande' } },
    { id: 'dalton', nombre: 'Daltonismo', ap: { style: 'material', appearanceMode: 'oscuro', palette: 'daltonismo', highContrast: false } },
    { id: 'aurora', nombre: 'Aurora', ap: { style: 'aurora', appearanceMode: 'oscuro', palette: 'estandar', highContrast: false } },
    { id: 'instrumento', nombre: 'Instrumento', ap: { style: 'instrumento', appearanceMode: 'oscuro', palette: 'estandar', highContrast: false } },
    { id: 'capas', nombre: 'Capas', ap: { style: 'capas', appearanceMode: 'oscuro', palette: 'estandar', highContrast: false } },
    { id: 'curva', nombre: 'Curva', ap: { style: 'curva', appearanceMode: 'oscuro', palette: 'estandar', highContrast: false } },
    { id: 'brisa', nombre: 'Brisa', ap: { style: 'brisa', appearanceMode: 'claro', palette: 'estandar', highContrast: false } },
    { id: 'brisaNoche', nombre: 'Brisa noche', ap: { style: 'brisa', appearanceMode: 'oscuro', palette: 'estandar', highContrast: false } },
    { id: 'velador', nombre: 'Velador', ap: { style: 'material', appearanceMode: 'oscuro', palette: 'pastel', highContrast: false, nightMode: 'on', nightLevel: 75 } }
  ];

  // ---------------------------------------------------------------------------
  // Resúmenes (día, noche, sensor y bomba). Puros: los prueba tests/resumen/probar.js.
  // ---------------------------------------------------------------------------
  /** Un punto cubre a lo más 15 min (un hueco más largo no cuenta como tiempo en ningún rango). */
  var PASO_MAX_S = 900;
  /** Un hueco de más de 25 min corta una baja o alta en dos (LibreLinkUp entrega puntos cada ~15 min). */
  var EP_HUECO_S = 1500;

  /** Une el historial local [[t,v]] y el de la lectura [{t,v}] entre desde y hasta: ordenado y sin puntos a menos de 4 min. */
  function unirHistorial(local, lectura, desde, hasta) {
    var todos = [], i;
    for (i = 0; local && i < local.length; i++) if (local[i]) todos.push({ t: +local[i][0], v: +local[i][1] });
    for (i = 0; lectura && i < lectura.length; i++) if (lectura[i]) todos.push({ t: +lectura[i].t, v: +lectura[i].v });
    todos.sort(function (a, b) { return a.t - b.t; });
    var out = [];
    for (i = 0; i < todos.length; i++) {
      var p = todos[i];
      if (!(p.t >= desde && p.t <= hasta) || !(p.v >= 10 && p.v <= 700)) continue;
      if (out.length && p.t - out[out.length - 1].t < 240) continue;
      out.push(p);
    }
    return out;
  }

  function rangoDe(v, c) {
    if (v <= c.urgLow) return 'ub';
    if (v < c.low) return 'b';
    if (v >= c.urgHigh) return 'ua';
    if (v > c.high) return 'a';
    return 'ok';
  }

  /**
   * Estadísticas de un período: minutos en cada rango, promedio, extremos y episodios
   * (bajas o altas de 15 min o más, o que llegaron a urgente).
   */
  function resumir(pts, c, hasta) {
    var r = { n: pts.length, min: { ub: 0, b: 0, ok: 0, a: 0, ua: 0 }, total: 0, prom: null,
      minimo: null, tMin: null, maximo: null, tMax: null, episodios: [] };
    if (!pts.length) return r;
    var suma = 0, ep = null;
    function cerrar() {
      if (!ep) return;
      ep.dur = Math.round((ep.hastaT - ep.ini) / 60);
      if (ep.dur >= 15 || ep.urgente) r.episodios.push(ep);
      ep = null;
    }
    for (var i = 0; i < pts.length; i++) {
      var p = pts[i], sig = i + 1 < pts.length ? pts[i + 1].t : Math.min(hasta, p.t + 300);
      var dur = Math.max(0, Math.min(sig - p.t, PASO_MAX_S));
      var k = rangoDe(p.v, c);
      r.min[k] += dur / 60; r.total += dur / 60; suma += p.v;
      if (r.minimo === null || p.v < r.minimo) { r.minimo = p.v; r.tMin = p.t; }
      if (r.maximo === null || p.v > r.maximo) { r.maximo = p.v; r.tMax = p.t; }
      var tipo = k === 'ub' || k === 'b' ? 'baja' : (k === 'a' || k === 'ua' ? 'alta' : null);
      if (ep && (tipo !== ep.tipo || p.t - ep.ultimo > EP_HUECO_S)) cerrar();
      if (tipo) {
        if (!ep) ep = { tipo: tipo, ini: p.t, extremo: p.v, tExtremo: p.t, urgente: false };
        if (tipo === 'baja' ? p.v < ep.extremo : p.v > ep.extremo) { ep.extremo = p.v; ep.tExtremo = p.t; }
        if (k === 'ub' || k === 'ua') ep.urgente = true;
        ep.ultimo = p.t;
        ep.hastaT = p.t + Math.max(dur, 60);
      }
    }
    cerrar();
    r.prom = Math.round(suma / pts.length);
    return r;
  }

  /** Porcentaje entero de `min` sobre el total (0 si no hay datos). */
  function pct(min, total) { return total > 0 ? Math.round(min / total * 100) : 0; }

  /**
   * Ventana de la noche (desde/hasta en minutos del día, en la hora local de `ahora`):
   * la noche en curso o, si ya terminó, la última. { ini, fin, enCurso } en epoch s.
   */
  function ventanaNoche(ahoraS, desdeMin, hastaMin) {
    var ahora = new Date(ahoraS * 1000);
    var m = ahora.getHours() * 60 + ahora.getMinutes();
    function en(diasAtras, min) {
      var d = new Date(ahora.getFullYear(), ahora.getMonth(), ahora.getDate() - diasAtras, Math.floor(min / 60), min % 60, 0, 0);
      return Math.floor(d.getTime() / 1000);
    }
    var cruza = desdeMin > hastaMin, ini, fin;
    if (cruza) {
      if (m >= desdeMin) { ini = en(0, desdeMin); fin = en(-1, hastaMin); }
      else if (m < hastaMin) { ini = en(1, desdeMin); fin = en(0, hastaMin); }
      else { ini = en(1, desdeMin); fin = en(0, hastaMin); }
    } else {
      if (m >= desdeMin) { ini = en(0, desdeMin); fin = en(0, hastaMin); }
      else { ini = en(1, desdeMin); fin = en(1, hastaMin); }
    }
    return { ini: ini, fin: fin, enCurso: ahoraS < fin };
  }

  /** Inicio del día local de `ahora` (epoch s). */
  function inicioDia(ahoraS) {
    var d = new Date(ahoraS * 1000);
    return Math.floor(new Date(d.getFullYear(), d.getMonth(), d.getDate()).getTime() / 1000);
  }

  /**
   * Consumo del reservorio (U/día) con los puntos [[t, U]] de los últimos días: suma lo que baja
   * e ignora las recargas. null si hay menos de 6 h de datos o no bajó nada.
   */
  function consumoReservorio(res, ahoraS) {
    var desde = ahoraS - 3 * 86400, pts = [], i;
    for (i = 0; res && i < res.length; i++) if (res[i] && res[i][0] >= desde && res[i][0] <= ahoraS + 600) pts.push(res[i]);
    if (pts.length < 2) return null;
    var usado = 0;
    for (i = 1; i < pts.length; i++) { var d = pts[i][1] - pts[i - 1][1]; if (d < 0) usado -= d; }
    var lapso = pts[pts.length - 1][0] - pts[0][0];
    if (lapso < 6 * 3600 || usado <= 0) return null;
    return { porDia: usado / lapso * 86400, horas: lapso / 3600 };
  }

  /** Sensor: día en curso (1 = primer día), vencimiento y horas que quedan. null si el inicio no es creíble. */
  function infoSensor(inicio, ahoraS, dias) {
    if (typeof inicio !== 'number' || !(ahoraS >= inicio) || ahoraS - inicio > 30 * 86400) return null;
    var vence = inicio + dias * 86400;
    return { dia: Math.floor((ahoraS - inicio) / 86400) + 1, dias: dias, vence: vence, quedanH: (vence - ahoraS) / 3600 };
  }

  var GVL = {
    hexARgb: hexARgb, rgbAHex: rgbAHex, lch: lch, tono: tono, contraste: contraste, luminancia: luminancia, deltaE: deltaE,
    ESTADOS: ESTADOS, NEUTRA: NEUTRA, PALETAS: PALETAS, MUESTRAS: MUESTRAS, CROMA_PERSONALIZADA: CROMA_PERSONALIZADA,
    semillasDe: semillasDe, normalizarColores: normalizarColores, esquemaAcento: esquemaAcento, esquemaNeutro: esquemaNeutro, paresContraste: paresContraste,
    cssNeutro: cssNeutro, cssPaleta: cssPaleta, cssViejo: cssViejo, claseNeutra: claseNeutra, claseAcento: claseAcento, claseFijos: claseFijos,
    aMmol: aMmol, deMmol: deMmol, textoValor: textoValor, nombreUnidad: nombreUnidad, rangoAMgdl: rangoAMgdl,
    esOscuro: esOscuro, minutosDe: minutosDe, exportarTema: exportarTema, importarTema: importarTema, PRESETS: PRESETS,
    VF: VF, coloresVentana: coloresVentana, componerColor: componer, contrastePeor: contrastePeor, margenesVentana: margenesVentana,
    escalaVentana: escalaVentana, opacidadVentana: opacidadVentana, desplAuto: desplAuto, colocarVentana: colocarVentana, lineasVentana: lineasVentana, dibujarVentana: dibujarVentana,
    unirHistorial: unirHistorial, rangoDe: rangoDe, resumir: resumir, pct: pct, ventanaNoche: ventanaNoche, inicioDia: inicioDia,
    consumoReservorio: consumoReservorio, infoSensor: infoSensor
  };
  if (typeof module !== 'undefined' && module.exports) module.exports = GVL;
  else raiz.GVLogica = GVL;
})(this);
