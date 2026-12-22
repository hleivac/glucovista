#!/usr/bin/env node
/*
 * Pruebas de los resúmenes de web/logica.js: unir historiales, tiempo en rango, episodios,
 * ventana de la noche, consumo del reservorio y vencimiento del sensor.
 * Uso: TZ=America/Santiago node tests/resumen/probar.js
 */
'use strict';
var L = require('../../web/logica.js');
var ok = 0, fallas = 0;
function check(c, msg) { if (c) ok++; else { fallas++; console.log('  FALLA: ' + msg); } }
function eq(a, b, msg) { check(a === b, msg + ' (esperado ' + JSON.stringify(a) + ', obtenido ' + JSON.stringify(b) + ')'); }

var C = { urgLow: 55, low: 70, high: 180, urgHigh: 250 };
var T0 = 1766300000;   // fijo

// ------------------------------------------------------------ unirHistorial
var local = [[T0, 100], [T0 + 300, 110], [T0 + 600, 5], [T0 + 900, 120]];
var lect = [{ t: T0 + 60, v: 101 }, { t: T0 + 1200, v: 130 }, { t: T0 + 99999, v: 140 }];
var u = L.unirHistorial(local, lect, T0, T0 + 3600);
eq(4, u.length, 'unir: sin duplicados cercanos, sin imposibles, sin fuera de período');
eq(T0, u[0].t, 'unir: ordenado');
eq(130, u[3].v, 'unir: incluye la lectura');
eq(0, L.unirHistorial(null, null, 0, 1).length, 'unir: sin datos');

// ------------------------------------------------------------ resumir
function serie(vals, paso) { return vals.map(function (v, i) { return { t: T0 + i * (paso || 300), v: v }; }); }
var r = L.resumir(serie([100, 100, 100, 100]), C, T0 + 1200);
eq(20, Math.round(r.total), 'resumir: 4 puntos cada 5 min = 20 min');
eq(100, L.pct(r.min.ok, r.total), 'resumir: todo en rango');
eq(0, r.episodios.length, 'resumir: sin episodios');
eq(100, r.prom, 'resumir: promedio');

// baja de 20 min (4 puntos) que llega a 66
r = L.resumir(serie([100, 68, 66, 67, 69, 90, 100]), C, T0 + 7 * 300);
eq(1, r.episodios.length, 'baja de 20 min = 1 episodio');
eq('baja', r.episodios[0].tipo, 'tipo baja');
eq(66, r.episodios[0].extremo, 'extremo de la baja');
eq(T0 + 600, r.episodios[0].tExtremo, 'hora del extremo');
eq(20, r.episodios[0].dur, 'duración de la baja');
eq(66, r.minimo, 'mínimo');
// baja corta (5 min, no urgente) no cuenta como episodio, pero sí como tiempo bajo
r = L.resumir(serie([100, 68, 100, 100]), C, T0 + 1200);
eq(0, r.episodios.length, 'baja de 5 min: no es episodio');
eq(5, Math.round(r.min.b), 'baja de 5 min: tiempo bajo');
// urgente corta sí cuenta
r = L.resumir(serie([100, 50, 100]), C, T0 + 900);
check(r.episodios.length === 1 && r.episodios[0].urgente, 'urgente baja corta: es episodio');
// hueco de 2 h: no cuenta como tiempo y corta el episodio
r = L.resumir([{ t: T0, v: 200 }, { t: T0 + 300, v: 210 }, { t: T0 + 600, v: 220 }, { t: T0 + 7800, v: 215 }, { t: T0 + 8100, v: 205 }], C, T0 + 8400);
eq(5 + 5 + 15 + 5 + 5, Math.round(r.total), 'hueco: a lo más 15 min por punto');
eq(1, r.episodios.length, 'hueco: la segunda alta (10 min) no alcanza a ser episodio');
eq(220, r.maximo, 'máximo');
// alta seguida de baja: dos episodios
r = L.resumir(serie([190, 200, 210, 220, 100, 60, 60, 60, 60]), C, T0 + 9 * 300);
eq(2, r.episodios.length, 'alta y luego baja: dos episodios');
eq('alta', r.episodios[0].tipo, 'primero la alta');
// LibreLinkUp: puntos cada ~15 min (con segundos de más) de una sola baja de 1 h -> un episodio
r = L.resumir([{ t: T0, v: 100 }, { t: T0 + 900, v: 65 }, { t: T0 + 1802, v: 64 }, { t: T0 + 2703, v: 66 }, { t: T0 + 3605, v: 68 }, { t: T0 + 4506, v: 100 }], C, T0 + 4800);
eq(1, r.episodios.length, 'puntos cada 15 min: una baja larga no se parte en varias');
eq(60, r.episodios[0].dur, 'puntos cada 15 min: la baja dura 1 h');
// un hueco de 40 min sí la corta
r = L.resumir([{ t: T0, v: 60 }, { t: T0 + 900, v: 60 }, { t: T0 + 3300, v: 60 }, { t: T0 + 4200, v: 60 }], C, T0 + 5100);
eq(2, r.episodios.length, 'hueco de 40 min: dos bajas');
// vacío
r = L.resumir([], C, T0);
check(r.n === 0 && r.prom === null && r.total === 0, 'resumir: vacío');
eq(0, L.pct(0, 0), 'pct sin datos');

// ------------------------------------------------------------ ventanaNoche (hora local)
function local_(a, m, d, h, mi) { return Math.floor(new Date(a, m - 1, d, h, mi).getTime() / 1000); }
var v = L.ventanaNoche(local_(2026, 12, 21, 8, 0), 22 * 60, 7 * 60);
eq(local_(2026, 12, 20, 22, 0), v.ini, 'noche: a las 8:00 es la de anoche (inicio)');
eq(local_(2026, 12, 21, 7, 0), v.fin, 'noche: termina hoy a las 7:00');
eq(false, v.enCurso, 'noche: ya terminó');
v = L.ventanaNoche(local_(2026, 12, 21, 3, 0), 22 * 60, 7 * 60);
check(v.ini === local_(2026, 12, 20, 22, 0) && v.enCurso, 'noche: a las 3:00 está en curso desde ayer');
v = L.ventanaNoche(local_(2026, 12, 21, 23, 0), 22 * 60, 7 * 60);
check(v.ini === local_(2026, 12, 21, 22, 0) && v.fin === local_(2026, 12, 22, 7, 0) && v.enCurso, 'noche: a las 23:00 empezó hoy');
v = L.ventanaNoche(local_(2026, 12, 21, 18, 0), 22 * 60, 7 * 60);
eq(local_(2026, 12, 20, 22, 0), v.ini, 'noche: a las 18:00 sigue siendo la de anoche');
v = L.ventanaNoche(local_(2026, 12, 21, 4, 0), 60, 6 * 60);
check(v.ini === local_(2026, 12, 21, 1, 0) && v.enCurso, 'noche sin cruzar medianoche: en curso');
v = L.ventanaNoche(local_(2026, 12, 21, 0, 30), 60, 6 * 60);
eq(local_(2026, 12, 20, 1, 0), v.ini, 'noche sin cruzar medianoche: antes de empezar = la de ayer');
eq(local_(2026, 12, 21, 0, 0), L.inicioDia(local_(2026, 12, 21, 18, 57)), 'inicio del día');

// ------------------------------------------------------------ consumoReservorio
var H = 3600, res = [];
for (var i = 0; i <= 24; i++) res.push([T0 + i * H, 100 - i * 1.5]);   // 1,5 U/h = 36 U/día
res.push([T0 + 25 * H, 200]);                                          // recarga
res.push([T0 + 26 * H, 198.5]);
var cr = L.consumoReservorio(res, T0 + 26 * H);
check(cr && Math.abs(cr.porDia - 37.5 / 26 * 24) < 0.01, 'reservorio: lo que bajó en 26 h, sin contar la recarga (' + (cr && cr.porDia) + ')');
eq(null, L.consumoReservorio([[T0, 100], [T0 + 2 * H, 98]], T0 + 2 * H), 'reservorio: menos de 6 h no alcanza');
eq(null, L.consumoReservorio([[T0, 100], [T0 + 8 * H, 100]], T0 + 8 * H), 'reservorio: sin consumo');
eq(null, L.consumoReservorio(null, T0), 'reservorio: sin datos');
cr = L.consumoReservorio([[T0 - 5 * 86400, 300], [T0, 100], [T0 + 12 * H, 88]], T0 + 12 * H);
check(cr && Math.abs(cr.porDia - 24) < 0.01, 'reservorio: solo los últimos 3 días');

// ------------------------------------------------------------ infoSensor
var s = L.infoSensor(T0 - 13 * 86400 - 3600, T0, 14);
check(s && s.dia === 14 && Math.round(s.quedanH) === 23, 'sensor: día 14, quedan 23 h');
eq(1, L.infoSensor(T0, T0, 14).dia, 'sensor: recién puesto = día 1');
eq(null, L.infoSensor(T0 + 10, T0, 14), 'sensor: inicio en el futuro');
eq(null, L.infoSensor(T0 - 40 * 86400, T0, 14), 'sensor: inicio de hace 40 días no es creíble');
eq(null, L.infoSensor(null, T0, 14), 'sensor: sin dato');

console.log(ok + ' comprobaciones correctas, ' + fallas + ' fallidas');
process.exit(fallas ? 1 : 0);
