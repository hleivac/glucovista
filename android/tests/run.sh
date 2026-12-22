#!/bin/sh
# Compila el núcleo de datos (Java puro, sin Android) y ejecuta las pruebas en el host.
set -e
cd "$(dirname "$0")/.."
OUT=$(mktemp -d)
CORE="Json Trend LluTime Reading KeyValue Transport GlucoException HttpTransport Hash RedSegura Settings LibreLinkUp Nightscout Demo Historial Familia WidgetTexto DataClient Ranges MiniPolicy StartPolicy Tonal VentanaFlotante Apariencia SecretBox SecretKeyValue AlertEngine ToneSynth Actualizacion"
FILES=""
for c in $CORE; do FILES="$FILES src/com/glucovista/app/$c.java"; done
javac -encoding UTF-8 --release 8 -Xlint:-options -d "$OUT" $FILES tests/CoreTest.java
java -cp "$OUT" CoreTest tests/fixtures/
