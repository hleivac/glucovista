#!/usr/bin/env node
/*
 * Pruebas de web/logica.js (la misma lógica que corre en la interfaz):
 *  1) contraste de TODAS las combinaciones estilo × modo × paleta × alto contraste × rango
 *     (AA = 4,5:1 en modo normal; AAA = 7:1 con alto contraste),
 *  2) exportar/importar tema (ida y vuelta y códigos inválidos),
 *  3) conversión de unidades y redondeo,
 *  4) decisión del modo automático (sistema vs horario).
 * Uso: node tests/temas/probar.js
 */
'use strict';
var L = require('../../web/logica.js');
var ok = 0, fallas = 0;
function check(c, msg) { if (c) ok++; else { fallas++; console.log('  FALLA: ' + msg); } }
function eq(a, b, msg) { check(a === b, msg + ' (esperado ' + JSON.stringify(a) + ', obtenido ' + JSON.stringify(b) + ')'); }

// ---------------------------------------------------------------- 1) contraste
var paletas = {};
Object.keys(L.PALETAS).forEach(function (k) { paletas[k] = { semillas: L.PALETAS[k].semillas, croma: L.PALETAS[k].croma }; });
// Paletas personalizadas extremas: grises, casi negro, casi blanco, colores muy saturados
[['gris', ['#808080', '#808080', '#808080', '#808080', '#808080']],
 ['oscura', ['#110000', '#001100', '#000011', '#111111', '#220022']],
 ['clara', ['#FFEEEE', '#EEFFEE', '#EEEEFF', '#FFFFEE', '#FFFFFF']],
 ['saturada', ['#FF0000', '#00FF00', '#0000FF', '#FFFF00', '#FF00FF']]].forEach(function (x) {
  paletas['pers-' + x[0]] = { semillas: x[1], croma: L.CROMA_PERSONALIZADA };
});
var combos = 0, peor = { r: 99 };
['material', 'ios'].forEach(function (estilo) {
  [true, false].forEach(function (oscuro) {
    [false, true].forEach(function (ac) {
      var n = L.esquemaNeutro(estilo, oscuro, ac);
      var minimo = ac ? 7 : 4.5;
      Object.keys(paletas).forEach(function (pk) {
        var p = paletas[pk];
        var semillas = p.semillas.concat([L.NEUTRA]);
        semillas.forEach(function (s, i) {
          var croma = i === 5 ? 4 : p.croma;
          var a = L.esquemaAcento(s, croma, oscuro, ac);
          L.paresContraste(estilo, n, a).forEach(function (par) {
            var r = L.contraste(par[1], par[2]);
            combos++;
            if (r < peor.r) peor = { r: r, d: [estilo, oscuro ? 'oscuro' : 'claro', ac ? 'AC' : '', pk, i, par[0]].join(' ') };
            check(r >= minimo, [estilo, oscuro ? 'oscuro' : 'claro', ac ? 'alto contraste' : 'normal', pk, ['ub', 'b', 'ok', 'a', 'ua', 'viejo'][i], par[0]].join(' / ') +
              ': ' + r.toFixed(2) + ' < ' + minimo + ' (' + par[1] + ' sobre ' + par[2] + ')');
          });
        });
      });
    });
  });
});
console.log('contraste: ' + combos + ' pares revisados; el más bajo ' + peor.r.toFixed(2) + ' (' + peor.d + ')');

// Los rangos de una misma paleta predefinida deben distinguirse entre sí (ΔE ≥ 15)
Object.keys(L.PALETAS).forEach(function (k) {
  var s = L.PALETAS[k].semillas;
  for (var i = 0; i < 5; i++) for (var j = i + 1; j < 5; j++) check(L.deltaE(s[i], s[j]) >= 15, k + ': rangos ' + i + ' y ' + j + ' muy parecidos');
});

// ---------------------------------------------------------------- 2) código de tema
var casos = [
  { style: 'material', appearanceMode: 'oscuro', palette: 'estandar', highContrast: false, numberSize: 'auto', units: 'mgdl' },
  { style: 'ios', appearanceMode: 'claro', palette: 'daltonismo', highContrast: true, numberSize: 'enorme', units: 'mmol' },
  { style: 'ios', appearanceMode: 'auto', palette: 'personalizada', highContrast: false, numberSize: 'grande', units: 'mgdl',
    customColors: '#FF4D6A,#E69F00,#009E73,#F0E442,#0072B2' }
];
casos.forEach(function (ap, i) {
  var cod = L.exportarTema(ap);
  check(cod.length <= 50, 'código corto (' + cod.length + ' caracteres): ' + cod);
  var r = L.importarTema(cod);
  check(r.ok, 'importa su propio código ' + cod + ': ' + r.error);
  if (r.ok) Object.keys(ap).forEach(function (k) { eq(ap[k], r.apariencia[k], 'ida y vuelta caso ' + i + ' ' + k); });
  var r2 = L.importarTema('  ' + cod.toLowerCase() + ' \n');
  check(r2.ok, 'tolera minúsculas y espacios');
});
var bueno = L.exportarTema(casos[0]);
[['', 'vacío'], ['hola', 'texto cualquiera'], ['GV2-MOE0AG-00', 'otra versión'], [bueno.substring(0, bueno.length - 1) + (bueno.slice(-1) === 'A' ? 'B' : 'A'), 'control alterado'],
 [bueno.replace('MOE0', 'MOE1'), 'un campo cambiado (control no coincide)'], ['GV1-MOX0AG-' + 'ZZ', 'personalizada sin colores'],
 ['GV1-MZE0AG-00', 'letra inválida'], [L.exportarTema(casos[2]).replace(/-[0-9A-F]{30}-/, '-FF4D6A-'), 'colores incompletos']].forEach(function (x) {
  var r = L.importarTema(x[0]);
  check(!r.ok && r.error, 'rechaza código inválido: ' + x[1]);
});

// ---------------------------------------------------------------- 3) unidades
eq('112', L.textoValor(112, 'mgdl'), 'mg/dL entero');
eq('6,2', L.textoValor(112, 'mmol'), '112 mg/dL = 6,2 mmol/L con coma');
eq('3,1', L.textoValor(55, 'mmol'), '55 -> 3,1');
eq('10,0', L.textoValor(180, 'mmol'), '180 -> 10,0 (un decimal siempre)');
eq('13,9', L.textoValor(250, 'mmol'), '250 -> 13,9');
eq('---', L.textoValor(null, 'mgdl'), 'sin valor mg/dL');
eq('-,-', L.textoValor(null, 'mmol'), 'sin valor mmol/L');
eq(70, L.deMmol(3.9), '3,9 mmol/L -> 70');
eq(180, L.deMmol(10.0), '10,0 -> 180');
eq(55, L.rangoAMgdl(3.1, 'mmol', 55), 'deslizador sin mover conserva el valor original exacto');
eq(56, L.rangoAMgdl(3.1, 'mmol', null), 'sin original: 3,1 -> 56');
eq(58, L.rangoAMgdl(3.2, 'mmol', 55), 'deslizador movido: 3,2 -> 58');
eq(181, L.rangoAMgdl(181, 'mgdl', 180), 'en mg/dL se usa tal cual');
for (var mg = 40; mg <= 400; mg++) {
  var ida = L.aMmol(mg), vuelta = L.deMmol(ida);
  check(Math.abs(vuelta - mg) <= 1, 'ida y vuelta ' + mg + ' -> ' + ida + ' -> ' + vuelta);
}

// ---------------------------------------------------------------- 4) modo automático
eq(true, L.esOscuro('oscuro', 34, false, 12 * 60), 'oscuro fijo');
eq(false, L.esOscuro('claro', 34, true, 2 * 60), 'claro fijo');
eq(true, L.esOscuro('auto', 29, true, 12 * 60), 'Android 10: sigue al sistema (oscuro) aunque sea de día');
eq(false, L.esOscuro('auto', 33, false, 23 * 60), 'Android 13: sigue al sistema (claro) aunque sea de noche');
eq(false, L.esOscuro('auto', 28, true, 12 * 60, '07:00', '20:00'), 'Android 9: por horario (12:00 claro) e ignora el sistema');
eq(true, L.esOscuro('auto', 21, null, 21 * 60, '07:00', '20:00'), 'Android 5: 21:00 oscuro');
eq(true, L.esOscuro('auto', 0, null, 6 * 60 + 59, '07:00', '20:00'), 'navegador: 06:59 oscuro');
eq(false, L.esOscuro('auto', 0, null, 7 * 60, '07:00', '20:00'), 'navegador: 07:00 claro');
eq(true, L.esOscuro('auto', 0, null, 20 * 60, '07:00', '20:00'), 'navegador: 20:00 ya oscuro');
eq(false, L.esOscuro('auto', 29, null, 10 * 60), 'Android 10 sin dato del sistema: horario por defecto');
eq(false, L.esOscuro('auto', 0, null, 23 * 60, '22:00', '06:00'), 'horario que cruza medianoche');

console.log('\n' + ok + ' comprobaciones correctas, ' + fallas + ' fallidas');
process.exit(fallas ? 1 : 0);
