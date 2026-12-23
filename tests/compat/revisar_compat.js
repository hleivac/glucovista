#!/usr/bin/env node
/*
 * Revisa que el JS entregado use solo lo disponible en Chromium 37 (WebView de Android 5.0).
 * 1) Debe parsear como ES5 (acorn, ecmaVersion 5).
 * 2) No debe usar APIs posteriores (Promise, fetch, closest, includes, Object.assign, ...),
 *    revisando los tokens (los comentarios no cuentan).
 * Uso: node revisar_compat.js <ruta-a-acorn> archivo.js [...]
 */
'use strict';
var fs = require('fs');
var acorn = require(process.argv[2]);
var GLOBALES = ['Promise', 'fetch', 'Symbol', 'Map', 'Set', 'WeakMap', 'WeakSet', 'Proxy', 'Reflect',
  'requestIdleCallback', 'IntersectionObserver', 'ResizeObserver', 'MutationObserver', 'URLSearchParams',
  'TextEncoder', 'TextDecoder', 'AbortController', 'BigInt', 'globalThis', 'queueMicrotask'];
var MIEMBROS = ['closest', 'includes', 'startsWith', 'endsWith', 'padStart', 'padEnd', 'repeat', 'find',
  'findIndex', 'fill', 'copyWithin', 'entries', 'values', 'flat', 'flatMap', 'append', 'prepend',
  'replaceWith', 'before', 'after', 'toggleAttribute', 'scrollTo', 'trunc', 'sign', 'isInteger',
  'registerProperty', 'animate', 'replaceAll', 'matchAll', 'at', 'key', 'code', 'isComposing',
  'getRootNode', 'attachShadow'];
var ESTATICOS = { Object: ['assign', 'entries', 'values', 'is', 'setPrototypeOf', 'getOwnPropertySymbols', 'fromEntries'],
  Array: ['from', 'of'], Number: ['isNaN', 'isFinite', 'isInteger', 'parseFloat', 'parseInt', 'EPSILON'],
  Math: ['trunc', 'sign', 'cbrt', 'log10', 'log2', 'hypot', 'fround', 'imul', 'clz32'], String: ['raw', 'fromCodePoint'] };

var fallas = 0;
process.argv.slice(3).forEach(function (archivo) {
  var src = fs.readFileSync(archivo, 'utf8');
  try {
    acorn.parse(src, { ecmaVersion: 5, sourceType: 'script' });
  } catch (e) {
    console.log('  FALLA ' + archivo + ': no es ES5 (' + e.message + ')');
    fallas++;
    return;
  }
  var toks = [];
  var t = acorn.tokenizer(src, { ecmaVersion: 5, locations: true });
  var tok;
  while ((tok = t.getToken()).type !== acorn.tokTypes.eof) toks.push(tok);
  var propios = 0;
  for (var i = 0; i < toks.length; i++) {
    var k = toks[i];
    if (k.type.label !== 'name') continue;
    var antes = toks[i - 1], antes2 = toks[i - 2];
    var esMiembro = antes && antes.type.label === '.';
    var linea = k.loc.start.line;
    if (!esMiembro && GLOBALES.indexOf(k.value) >= 0) {
      console.log('  FALLA ' + archivo + ':' + linea + ' usa ' + k.value + ' (no existe en Chromium 37)');
      propios++;
    }
    if (esMiembro && antes2 && antes2.type.label === 'name' && Object.prototype.hasOwnProperty.call(ESTATICOS, antes2.value) && ESTATICOS[antes2.value].indexOf(k.value) >= 0) {
      console.log('  FALLA ' + archivo + ':' + linea + ' usa ' + antes2.value + '.' + k.value);
      propios++;
    } else if (esMiembro && MIEMBROS.indexOf(k.value) >= 0) {
      console.log('  FALLA ' + archivo + ':' + linea + ' usa .' + k.value + ' (posterior a Chromium 37)');
      propios++;
    }
  }
  if (propios) fallas += propios; else console.log('  ok    ' + archivo + ': ES5 y solo APIs de Chromium 37');
});
process.exit(fallas ? 1 : 0);
