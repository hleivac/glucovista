#!/bin/bash
# Prueba en el host (g++) las funciones puras del firmware: fechas de LibreLinkUp, antigüedad,
# validaciones del portal, red local, selección de Nightscout y flechas.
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
  // H-03: clave del punto de acceso
  char p1[11], p2[11];
  makeApPassword(rndFijo, p1); makeApPassword(rndFijo, p2);
  eq((long long)strlen(p1), 10, "clave de 10 caracteres");
  si(strcmp(p1, p2) != 0, "claves distintas");
  si(strcmp(p1, "glucovista") != 0, "no es la clave fija anterior");
  bool amb = false;
  for (const char* q = p1; *q; q++) if (strchr("0O1lI", *q)) amb = true;
  no(amb, "sin caracteres ambiguos");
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
