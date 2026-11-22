#!/usr/bin/env node
/*
 * Genera web/temas.css con clases estáticas (sin var(), compatible con Chromium 37):
 *   - neutros:  body.nMo0 … (estilo Material/iPhone × oscuro/claro × contraste normal/alto)
 *   - acentos:  body.tEo0ok … (paleta × modo × contraste × rango; dato viejo = tVo0 …)
 *   - fijos:    body.fEo0 … (colores de rango del indicador y del gráfico)
 * Usa web/logica.js, la MISMA lógica que la interfaz usa en tiempo real para la paleta
 * personalizada. También escribe el archivo de control para las pruebas de Java.
 * Uso: node web/tools/generar_temas.js
 */
'use strict';
var fs = require('fs');
var path = require('path');
var L = require('../logica.js');

var raiz = path.resolve(__dirname, '..', '..');
var css = '/* GENERADO por web/tools/generar_temas.js — no editar a mano. */\n';
var estilos = ['material', 'ios'];
[true, false].forEach(function (oscuro) {
  [false, true].forEach(function (ac) {
    estilos.forEach(function (e) { css += L.cssNeutro(e, oscuro, ac); });
    Object.keys(L.PALETAS).forEach(function (k) {
      var p = L.PALETAS[k];
      css += L.cssPaleta(p.codigo, p.semillas, p.croma, oscuro, ac);
    });
    css += L.cssViejo(oscuro, ac);
  });
});
fs.writeFileSync(path.join(raiz, 'web', 'temas.css'), css);

// Archivo de control para Tonal.java / Apariencia.java
var control = { tonos: [], paletas: {} };
Object.keys(L.PALETAS).forEach(function (k) {
  var p = L.PALETAS[k];
  control.paletas[k] = { semillas: p.semillas, croma: p.croma };
  p.semillas.forEach(function (s) {
    [10, 30, 52, 72, 80, 85, 92].forEach(function (t) {
      control.tonos.push({ semilla: s, tono: t, croma: p.croma, esperado: L.tono(s, t, p.croma) });
    });
  });
});
[[L.NEUTRA, 24, 4], [L.NEUTRA, 70, 4], [L.NEUTRA, 88, 6], ['#123456', 30, 70], ['#FEDCBA', 92, 70]].forEach(function (x) {
  control.tonos.push({ semilla: x[0], tono: x[1], croma: x[2], esperado: L.tono(x[0], x[1], x[2]) });
});
// Ventana flotante: los mismos colores en VentanaFlotante.java (prueba cruzada en CoreTest)
control.ventana = [];
var PERS = '#808080,#110000,#FFFFEE,#00FF00,#0000FF';
['estandar', 'daltonismo', 'pastel', 'personalizada'].forEach(function (pal) {
  [true, false].forEach(function (osc) {
    [false, true].forEach(function (ac) {
      [40, 72, 100].forEach(function (op) {
        for (var est = 0; est <= 5; est++) {
          [false, true].forEach(function (al) {
            if (ac && op !== 72) return;
            var ap = { palette: pal, customColors: PERS, highContrast: ac, floatOpacity: op };
            var k = L.coloresVentana(est, ap, osc, al);
            control.ventana.push({ paleta: pal, oscuro: osc, ac: ac, opacidad: op, estado: est, alerta: al,
              fondo: k.fondo, borde: k.borde, acento: k.acento, valor: k.valor, texto: k.texto, texto2: k.texto2, sombra: k.sombra, bordeDp: k.bordeDp });
          });
        }
      });
    });
  });
});
fs.writeFileSync(path.join(raiz, 'android', 'tests', 'fixtures', 'tonos.json'), JSON.stringify(control, null, 1));
console.log('temas.css: ' + Math.round(css.length / 1024) + ' KB, ' + css.split('\n').length + ' líneas; tonos.json: ' + control.tonos.length + ' casos');
