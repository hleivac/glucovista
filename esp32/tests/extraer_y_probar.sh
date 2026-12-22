#!/bin/bash
# Prueba en el host (g++) las funciones puras del firmware: fechas de LibreLinkUp, antigüedad,
# validaciones del portal, red local, selección de Nightscout, flechas y datos extra (delta, sensor, bomba, fechas ISO).
# Las copia del .ino tal cual (bloque «PURAS» + lluTrend/nsTrend), para probar exactamente el mismo código.
# Incluye como casos de regresión las pruebas de concepto de la revisión de seguridad (H-02, H-03, H-08,
# H-14, H-15, H-17, I-02, I-03).
set -euo pipefail
cd "$(dirname "$0")"
T=$(mktemp -d)
trap 'rm -rf "$T"' EXIT
python3 - ../glucovista-cyd.ino "$T/funcs.h" <<'PY'
import sys
src = open(sys.argv[1], encoding='utf-8').read()
a = src.index('// >>> PURAS'); b = src.index('// <<< PURAS')
out = [src[a:b]]
for name in ['int lluTrend', 'int nsTrend']:
    i = src.index(name + '(')
    depth = 0; j = src.index('{', i); k = j
    while True:
        if src[k] == '{': depth += 1
        elif src[k] == '}':
            depth -= 1
            if depth == 0: break
        k += 1
    out.append(src[i:k+1])
open(sys.argv[2], 'w').write('\n\n'.join(out) + '\n')
PY
cat > "$T/t.cpp" <<'CPP'
#include <cstdio>
#include <cstring>
#include <strings.h>
#include <cctype>
#include <ctime>
#include <cstdlib>
#include <cstdint>
#include <cmath>
#include "funcs.h"
int fallas = 0;
void eq(long long a, long long b, const char* m) { if (a != b) { printf("FALLA %s: %lld != %lld\n", m, a, b); fallas++; } else printf("ok    %s\n", m); }
void si(bool c, const char* m) { eq(c ? 1 : 0, 1, m); }
void no(bool c, const char* m) { eq(c ? 1 : 0, 0, m); }
void streq(const char* a, const char* b, const char* m) { if (strcmp(a, b)) { printf("FALLA %s: '%s' != '%s'\n", m, a, b); fallas++; } else printf("ok    %s\n", m); }
static uint32_t semilla = 12345;
uint32_t rndFijo(void) { semilla = semilla * 1103515245u + 12345u; return semilla >> 8; }
int main() {
  const time_t NOW = 1795129500;   // 19/11/2026 23:05 UTC (la de la PoC)
  // Fechas
  eq(parseLluTime("11/19/2026 11:05:00 PM", true), 1795129500LL, "FactoryTimestamp PM UTC");
  eq(parseLluTime("11/19/2026 12:00:00 AM", true), 1795046400LL, "medianoche");
  eq(parseLluTime("11/19/2026 12:00:00 PM", true), 1795089600LL, "mediodia");
  eq(parseLluTime("1/2/2027 3:04 PM", true), 1798902240LL, "sin segundos");
  eq(parseLluTime("basura", true), 0, "ilegible = 0");
  eq(parseLluTime("", true), 0, "vacio = 0");
  eq(parseLluTime("13/1/2026 1:00:00 PM", true), 0, "mes 13 = 0");
  eq(parseLluTime("2/31/2026 1:00:00 PM", true), 0, "I-03: 31 de febrero = 0 (PoC)");
  eq(parseLluTime("2/29/2026 1:00:00 PM", true), 0, "I-03: 29/02 en año no bisiesto = 0");
  si(parseLluTime("2/29/2028 1:00:00 PM", true) > 0, "29/02 en año bisiesto");
  eq(daysFromCivil(2040, 1, 1) * 86400LL, 2208988800LL, "I-03: sin desborde después de 2038");
  setenv("TZ", "<-03>3", 1); tzset();
  eq(parseLluTime("11/19/2026 8:05:00 PM", false), 1795129500LL, "Timestamp local UTC-3");
  // H-17: sellos de LibreLinkUp
  eq(lluTimeOf("11/19/2026 11:05:00 PM", "11/19/2026 8:05:00 PM", NOW + 60), 1795129500LL, "H-17: sellos coherentes");
  eq(lluTimeOf("11/19/2026 11:05:00 PM", "11/19/2026 8:12:00 PM", NOW + 60), 0, "H-17: desfase de 3 h 7 min = incoherente");
  eq(lluTimeOf("basura", "11/19/2026 8:05:00 PM", NOW + 60), 0, "H-17: Factory ilegible no usa el respaldo");
  eq(lluTimeOf("", "11/19/2026 8:05:00 PM", NOW + 60), 1795129500LL, "H-17: solo Timestamp, pasado");
  eq(lluTimeOf("", "11/19/2026 8:30:00 PM", NOW + 60), 0, "H-17: solo Timestamp futuro = descartado");
  // H-02 / I-02: antigüedad y vigencia (PoC: lectura +3 h y 5:29 con umbral 5)
  eq(minutesAgoAt(NOW + 3 * 3600, NOW), -1, "H-02: lectura 3 h en el futuro = vieja (PoC)");
  no(freshAt(NOW + 3 * 3600, NOW, 5), "H-02: lectura futura nunca vigente");
  si(freshAt(NOW + 300, NOW, 5), "5 min en el futuro: tolerancia de reloj");
  eq(minutesAgoAt(NOW - 5 * 60 - 29, NOW), 5, "I-02: 5:29 = 5 min (piso, sin sumar 30 s)");
  no(freshAt(NOW - 5 * 60 - 29, NOW, 5), "I-02: 5:29 con umbral 5 = viejo (como la app; PoC)");
  si(freshAt(NOW - 5 * 60, NOW, 5), "5:00 justos = vigente");
  eq(minutesAgoAt(0, NOW), -1, "sin hora = -1");
  // Valores
  no(validGlucose(NAN), "NaN no es lectura");
  no(validGlucose(0), "0 no es lectura");
  no(validGlucose(701), "701 fuera de rango");
  si(validGlucose(112), "112 válido");
  // H-02: Nightscout con una entrada futura y una real
  double d1[] = {(NOW + 86400.0) * 1000, (NOW - 60.0) * 1000};
  double s1[] = {110, 123};
  eq(pickNewestNs(d1, s1, 2, NOW, true), 1, "H-02: la entrada futura no tapa la real");
  double d2[] = {0, (NOW - 120.0) * 1000, (NOW - 60.0) * 1000};
  double s2[] = {120, 118, NAN};
  eq(pickNewestNs(d2, s2, 3, NOW, true), 1, "sin fecha y NaN se saltan");
  double d3[] = {(NOW + 7200.0) * 1000};
  double s3[] = {140};
  eq(pickNewestNs(d3, s3, 1, NOW, true), -1, "solo futura: ninguna");
  // H-03 / H-15: listas blancas y validaciones
  const char* const R[] = {"global", "la", "us", "eu"};
  si(inList("eu", R, 4), "región en la lista");
  no(inList("x.example.org/#", R, 4), "H-03: región inyectada rechazada (PoC)");
  no(inList("a@atacante.tld/#", R, 4), "H-03: región con @ rechazada");
  si(regionTokenOk("eu2"), "H-15: redirección eu2");
  no(regionTokenOk("EU"), "H-15: mayúsculas no");
  no(regionTokenOk("x.y"), "H-15: punto no");
  no(regionTokenOk("abcdef"), "H-15: más de 5 no");
  si(versionOk("4.16.0"), "H-15: versión válida");
  no(versionOk("4.16.0\r\nX: y"), "H-15: versión con salto de línea");
  no(versionOk("v4"), "H-15: versión sin dígito inicial");
  no(versionOk("12345678901234567"), "H-15: versión muy larga");
  // H-03: URL de Nightscout
  char n[256];
  si(nsNormalize(" Mi.NS.cl/ ", n, sizeof n), "URL sin esquema");
  streq(n, "https://mi.ns.cl", "normalizada https + minúsculas + sin /");
  si(nsNormalize("http://192.168.1.5:1337//", n, sizeof n), "http local");
  streq(n, "http://192.168.1.5:1337", "http local normalizada");
  no(nsNormalize("javascript:alert(1)", n, sizeof n), "URL inválida");
  no(nsNormalize("https://a.cl/x?token=1", n, sizeof n), "URL con ? rechazada");
  no(nsNormalize("https://user@atacante.tld", n, sizeof n), "URL con @ rechazada");
  no(nsNormalize("", n, sizeof n), "URL vacía");
  // H-14: red local
  si(isLocalHost("192.168.1.5"), "local 192.168");
  si(isLocalHost("10.0.0.2"), "local 10/8");
  si(isLocalHost("172.20.1.1"), "local 172.16/12");
  si(isLocalHost("nightscout.local"), "local .local");
  si(isLocalHost("raspberrypi"), "local sin dominio");
  si(isLocalHost("fd00::1"), "local IPv6 ULA");
  no(isLocalHost("8.8.8.8"), "pública 8.8.8.8");
  no(isLocalHost("172.32.0.1"), "pública 172.32");
  no(isLocalHost("ns.ejemplo.cl"), "pública con dominio");
  no(isLocalHost("999.1.1.1"), "IP inválida");
  si(httpPublic("http://ns.ejemplo.cl"), "H-14: http público");
  no(httpPublic("http://192.168.1.5:1337"), "H-14: http local");
  no(httpPublic("https://ns.ejemplo.cl"), "https nunca es http público");
  // H-08: rangos
  si(rangesOk(55, 70, 180, 250), "rangos por defecto");
  no(rangesOk(55, 190, 180, 250), "H-08: baja > alta rechazado");
  no(rangesOk(70, 70, 180, 250), "H-08: iguales rechazado");
  int v = 99;
  no(parseIntField("", 30, 150, &v), "H-08: campo vacío NO pasa al mínimo (PoC)");
  eq(v, 99, "H-08: el valor anterior se conserva");
  no(parseIntField("abc", 30, 150, &v), "H-08: no numérico");
  no(parseIntField("12x", 30, 150, &v), "H-08: número con basura");
  no(parseIntField("10", 30, 150, &v), "H-08: fuera de rango");
  si(parseIntField(" 60 ", 30, 150, &v), "número válido");
  eq(v, 60, "valor leído");
  // Dato viejo automático por fuente
  eq(staleDefault(false), 5, "automático LibreLinkUp = 5");
  eq(staleDefault(true), 10, "automático Nightscout = 10");
  eq(staleEffective(0, true), 10, "0 = automático (Nightscout)");
  eq(staleEffective(0, false), 5, "0 = automático (LibreLinkUp)");
  eq(staleEffective(15, true), 15, "valor elegido se respeta");
  eq(staleEffective(99, false), 5, "valor inválido = automático");
  si(parseStaleField("", &v) && v == 0, "campo vacío = automático");
  si(parseStaleField("  ", &v) && v == 0, "solo espacios = automático");
  si(parseStaleField("10", &v) && v == 10, "10 elegido se guarda tal cual");
  si(parseStaleField("5", &v) && v == 5, "5 elegido se guarda tal cual");
  no(parseStaleField("0", &v), "0 no es válido");
  no(parseStaleField("61", &v), "61 no es válido");
  no(parseStaleField("abc", &v), "no numérico");
  // H-03: clave del punto de acceso
  char p1[11], p2[11];
  makeApPassword(rndFijo, p1); makeApPassword(rndFijo, p2);
  eq((long long)strlen(p1), 10, "clave de 10 caracteres");
  si(strcmp(p1, p2) != 0, "claves distintas");
  si(strcmp(p1, "glucovista") != 0, "no es la clave fija anterior");
  bool amb = false;
  for (const char* q = p1; *q; q++) if (strchr("0O1lI", *q)) amb = true;
  no(amb, "sin caracteres ambiguos");
  // Datos extra: delta
  {
    double t[] = {1000, 1060, 1300, 1500, 0}, m[] = {100, 102, 110, 999, NAN};
    int d = 77;
    si(deltaFrom(t, m, 5, 1600, 120, &d), "delta con lectura de hace 5 min");
    eq(d, 10, "delta = +10 (contra la de hace 300 s)");
    double t2[] = {1500}, m2[] = {100};
    no(deltaFrom(t2, m2, 1, 1600, 120, &d), "sin lectura de hace 2,5 a 10 min: sin delta");
    double t3[] = {1000}, m3[] = {100};
    no(deltaFrom(t3, m3, 1, 1700, 120, &d), "lectura de hace más de 10 min: sin delta");
    double t4[] = {1400}, m4[] = {100};
    si(deltaFrom(t4, m4, 1, 1600, 96, &d), "delta normalizado a 5 min");
    eq(d, -6, "delta = -4 en 200 s -> -6 cada 5 min");
    double t5[] = {1300}, m5[] = {40};
    no(deltaFrom(t5, m5, 1, 1600, 300, &d), "cambio no creíble (> 100 en 5 min): sin delta");
    double t6[] = {1300}, m6[] = {NAN};
    no(deltaFrom(t6, m6, 1, 1600, 120, &d), "valor anterior NaN: sin delta");
  }
  // Datos extra: sensor
  eq(sensorStartValid(NOW - 86400, NOW), NOW - 86400, "inicio del sensor en segundos");
  eq(sensorStartValid((NOW - 86400) * 1000.0, NOW), NOW - 86400, "inicio del sensor en ms");
  eq(sensorStartValid(NOW + 3600, NOW), 0, "inicio en el futuro: no");
  eq(sensorStartValid(NOW - 31 * 86400.0, NOW), 0, "más de 30 días: no");
  eq(sensorStartValid(NAN, NOW), 0, "sin inicio: no");
  eq(sensorStartValid(0, NOW), 0, "inicio 0: no");
  eq(sensorDay(NOW - 10, NOW), 1, "día 1");
  eq(sensorDay(NOW - 13 * 86400 - 5, NOW), 14, "día 14");
  eq(sensorDay(0, NOW), 0, "sin sensor: día 0");
  eq(sensorDay(NOW + 100, NOW), 0, "inicio después de ahora: día 0");
  // Datos extra: bomba
  si(pumpFresh(NOW - 1800, NOW), "bomba de hace 30 min: vigente");
  no(pumpFresh(NOW - 1801, NOW), "bomba de hace más de 30 min: no");
  no(pumpFresh(NOW + 601, NOW), "bomba del futuro: no");
  no(pumpFresh(0, NOW), "sin hora de bomba: no");
  si(inRangeD(5, 0, 10), "en rango"); no(inRangeD(NAN, 0, 10), "NaN no está en rango"); no(inRangeD(11, 0, 10), "fuera de rango");
  // Fechas ISO de Nightscout
  eq(isoUtc("2026-11-19T23:05:00.000Z"), 1795129500LL, "ISO con Z y milisegundos");
  eq(isoUtc("2026-11-19T23:05:00Z"), 1795129500LL, "ISO con Z");
  eq(isoUtc("2026-11-19T20:05:00-03:00"), 1795129500LL, "ISO con desfase -03:00");
  eq(isoUtc("2026-11-20T00:05:00+0100"), 1795129500LL, "ISO con desfase +0100");
  eq(isoUtc("2026-11-19T23:05:00"), 1795129500LL, "ISO sin zona = UTC");
  eq(isoUtc("2026-02-30T10:00:00Z"), 0, "ISO 30 de febrero: no");
  eq(isoUtc("2026-11-19 23:05:00Z"), 0, "ISO sin T: no");
  eq(isoUtc("2026-11-19T23:05:00Zbasura"), 0, "ISO con basura: no");
  eq(isoUtc("2026-11-19T23:05:00."), 0, "ISO con punto sin decimales: no");
  eq(isoUtc(""), 0, "ISO vacío: no");
  eq(isoUtc(nullptr), 0, "ISO nulo: no");
  // Números cortos
  char nb[16];
  numShort(1.35, 2, nb, sizeof nb); streq(nb, "1,35", "1,35");
  numShort(2.0, 2, nb, sizeof nb); streq(nb, "2", "2 sin decimales");
  numShort(0.5, 2, nb, sizeof nb); streq(nb, "0,5", "0,5 sin cero sobrante");
  numShort(-0.001, 2, nb, sizeof nb); streq(nb, "0", "-0 se muestra 0");
  numShort(-1.25, 2, nb, sizeof nb); streq(nb, "-1,25", "negativo");
  // Flechas
  eq(lluTrend(1), -2, "LLU 1"); eq(lluTrend(3), 0, "LLU 3"); eq(lluTrend(5), 2, "LLU 5"); eq(lluTrend(0), 99, "LLU 0");
  eq(nsTrend("DoubleUp"), 3, "NS DoubleUp"); eq(nsTrend("DoubleDown"), -3, "NS DoubleDown");
  eq(nsTrend("FortyFiveDown"), -1, "NS 45 down"); eq(nsTrend("NONE"), 99, "NS desconocida");
  printf("%s\n", fallas ? "HAY FALLAS" : "TODO OK");
  return fallas;
}
CPP
g++ -std=c++17 -Wall -Wno-unused-function -o "$T/t" "$T/t.cpp" -I"$T"
"$T/t"
