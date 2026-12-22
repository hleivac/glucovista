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
// Cada estilo de COD.style debe volver por su código (la 2.5.1 agregó Brisa = 'B')
['material', 'ios', 'aurora', 'instrumento', 'capas', 'curva', 'brisa'].forEach(function (st) {
  casos.push({ style: st, appearanceMode: 'claro', palette: 'estandar', highContrast: false, numberSize: 'auto', units: 'mgdl' });
});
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

// ---------------------------------------------------------------- 5) ventana flotante (vidrio)
var peorNum = 99, peorTxt = 99, minOp = { osc: 0, cla: 0 };
['estandar', 'daltonismo', 'pastel', 'personalizada'].forEach(function (pal) {
  [true, false].forEach(function (osc) {
    [false, true].forEach(function (ac) {
      for (var est = 0; est <= 5; est++) {
        var ap = { palette: pal, customColors: '#808080,#110000,#FFFFEE,#00FF00,#0000FF', highContrast: ac, floatOpacity: 72 };
        var k = L.coloresVentana(est, ap, osc, false), q = pal + (osc ? ' oscuro' : ' claro') + (ac ? ' AC' : '') + ' ' + est;
        if (ac) {
          check(L.contraste(k.valor, k.vidrio) >= 7 && L.contraste(k.texto, k.vidrio) >= 7, 'ventana AC ≥ 7 ' + q);
          continue;
        }
        var cn = L.contrastePeor(k.valor, k.fondo), ct = Math.min(L.contrastePeor(k.texto, k.fondo), L.contrastePeor(k.texto2, k.fondo));
        check(cn >= 3, 'ventana 72 %: número ≥ 3 sobre blanco y negro ' + q + ' (' + cn.toFixed(2) + ')');
        check(ct >= 4.5, 'ventana 72 %: textos ≥ 4,5 sobre blanco y negro ' + q + ' (' + ct.toFixed(2) + ')');
        check(L.contraste(k.texto2, k.sombra) >= 7, 'ventana: texto ≥ 7 sobre la sombra ' + q);
        peorNum = Math.min(peorNum, cn); peorTxt = Math.min(peorTxt, ct);
        // opacidad mínima con la que los textos pasan sin ayuda de la sombra
        for (var op = 40; op <= 100; op++) {
          ap.floatOpacity = op;
          var k2 = L.coloresVentana(est, ap, osc, false);
          if (Math.min(L.contrastePeor(k2.texto, k2.fondo), L.contrastePeor(k2.texto2, k2.fondo)) >= 4.5 &&
              L.contrastePeor(k2.valor, k2.fondo) >= 3) { minOp[osc ? 'osc' : 'cla'] = Math.max(minOp[osc ? 'osc' : 'cla'], op); break; }
        }
      }
    });
  });
});
console.log('ventana flotante, peor caso con 72 %: número ' + peorNum.toFixed(2) + ':1, textos ' + peorTxt.toFixed(2) +
  ':1; opacidad mínima sin ayuda de la sombra: oscuro ' + minOp.osc + ' %, claro ' + minOp.cla + ' %');
check(minOp.osc <= 72 && minOp.cla <= 72, 'la opacidad por defecto (72 %) basta sin sombra');
var mg = L.margenesVentana(1920, 1080, 2, true, 'ar-der');
eq(67, mg.x, 'ventana: margen TV 3,5 %'); eq(43, mg.y, 'ventana: margen TV 4 %');
eq(144, L.margenesVentana(1080, 2400, 2.625, false, 'ab-izq').y, 'ventana: teléfono abajo 6 %');
eq(0.8, L.escalaVentana('pequeno'), 'escala pequeño'); eq(1.3, L.escalaVentana('grande'), 'escala grande');
eq(40, L.opacidadVentana(10), 'opacidad mínima');
// Colocación (igual que VentanaFlotante.colocar): 6 anclas × desplazamientos × pantallas, siempre dentro
[[1920, 1080, 2, true], [3840, 2160, 3, true], [1080, 2400, 2.625, false], [2400, 1080, 2.625, false]].forEach(function (pa) {
  L.VF.POSICIONES.forEach(function (pos) {
    [[272, 90], [360, 112], [468, 146]].forEach(function (v) {
      [-1, 0, 35, 250].forEach(function (d) {
        var r = L.colocarVentana(pa[0], pa[1], v[0], v[1], pa[2], pa[3], pos, d, d);
        check(r.l >= 0 && r.t >= 0 && r.r <= pa[0] && r.b <= pa[1], 'ventana dentro de ' + pa[0] + 'x' + pa[1] + ' ' + pos + ' ' + d);
      });
    });
  });
});
var rc = L.colocarVentana(1920, 1080, 360, 112, 2, true, 'ar-izq', -1, -1);
check(rc.l === 67 && rc.t === 43, 'arriba izquierda en la zona segura del TV (igual que Java)');
rc = L.colocarVentana(1920, 1080, 360, 112, 2, true, 'ab-cen', 100, 0);
check(rc.l === 780 && rc.b === 1080, 'abajo al centro pegada al borde');
eq('ar-izq', L.VF.POSICION_DEF, 'posición por defecto'); eq(72, L.opacidadVentana('x'), 'opacidad por defecto');

console.log('\n' + ok + ' comprobaciones correctas, ' + fallas + ' fallidas');
process.exit(fallas ? 1 : 0);
