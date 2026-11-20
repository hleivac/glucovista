#!/bin/bash
# Prueba en el host (g++) las funciones puras del firmware: fechas de LibreLinkUp y flechas.
# Las extrae del .ino tal cual, para probar exactamente el mismo código.
set -euo pipefail
cd "$(dirname "$0")"
T=$(mktemp -d)
trap 'rm -rf "$T"' EXIT
python3 - ../glucovista-cyd.ino "$T/funcs.h" <<'PY'
import re, sys
src = open(sys.argv[1], encoding='utf-8').read()
out = []
for name in ['long daysFromCivil', 'time_t parseLluTime', 'int lluTrend', 'int nsTrend']:
    i = src.index(name + '(')
    depth = 0; j = src.index('{', i)
    k = j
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
#include <cctype>
#include <ctime>
#include <cstdlib>
#include "funcs.h"
int fallas = 0;
void eq(long long a, long long b, const char* m) { if (a != b) { printf("FALLA %s: %lld != %lld\n", m, a, b); fallas++; } else printf("ok    %s\n", m); }
int main() {
  eq(parseLluTime("11/19/2026 11:05:00 PM", true), 1795129500LL, "FactoryTimestamp PM UTC");
  eq(parseLluTime("11/19/2026 12:00:00 AM", true), 1795046400LL, "medianoche");
  eq(parseLluTime("11/19/2026 12:00:00 PM", true), 1795089600LL, "mediodia");
  eq(parseLluTime("1/2/2027 3:04 PM", true), 1798902240LL, "sin segundos");
  eq(parseLluTime("basura", true), 0, "ilegible = 0");
  eq(parseLluTime("", true), 0, "vacio = 0");
  eq(parseLluTime("13/1/2026 1:00:00 PM", true), 0, "mes 13 = 0");
  setenv("TZ", "<-03>3", 1); tzset();
  eq(parseLluTime("11/19/2026 8:05:00 PM", false), 1795129500LL, "Timestamp local UTC-3");
  eq(lluTrend(1), -2, "LLU 1"); eq(lluTrend(3), 0, "LLU 3"); eq(lluTrend(5), 2, "LLU 5"); eq(lluTrend(0), 99, "LLU 0");
  eq(nsTrend("DoubleUp"), 3, "NS DoubleUp"); eq(nsTrend("DoubleDown"), -3, "NS DoubleDown");
  eq(nsTrend("FortyFiveDown"), -1, "NS 45 down"); eq(nsTrend("NONE"), 99, "NS desconocida");
  printf("%s\n", fallas ? "HAY FALLAS" : "TODO OK");
  return fallas;
}
CPP
g++ -std=c++17 -o "$T/t" "$T/t.cpp" -I"$T"
"$T/t"
