#!/bin/bash
# Construye GlucoVista-<versión>.apk sin Gradle (ver TOOLING del proyecto):
# javac -> dx (dex2jar) -> smali (apktool) -> apktool b -> uber-apk-signer.
# Variables opcionales: TOOLS (carpeta de herramientas), OUT (carpeta de salida).
#
# FIRMA (obligatoria): llave privada del dueño, guardada FUERA del repositorio. Se toma de
#   GV_KS        ruta del keystore (.jks)
#   GV_KS_ALIAS  alias de la llave
#   GV_KS_PASS   clave del keystore (y de la llave, salvo que se indique GV_KS_KEY_PASS)
# o de un archivo con esas líneas VARIABLE=valor cuya ruta se indica en GV_SIGNING_ENV, p. ej.:
#   GV_SIGNING_ENV=/ruta/privada/signing.env android/build.sh
# Si faltan, el script se detiene: nunca se firma en silencio con una llave debug pública.
set -euo pipefail
cd "$(dirname "$0")"
HERE=$(pwd)
TOOLS=${TOOLS:-/home/claude/tools}
OUT=${OUT:-$HERE/../builds}
VERSION=2.5.1

if [ -n "${GV_SIGNING_ENV:-}" ]; then
  [ -r "$GV_SIGNING_ENV" ] || { echo "ERROR: no se puede leer GV_SIGNING_ENV=$GV_SIGNING_ENV" >&2; exit 2; }
  # Solo se aceptan las variables de firma (no se ejecuta el archivo).
  while IFS='=' read -r k v; do
    case "$k" in
      GV_KS|GV_KS_ALIAS|GV_KS_PASS|GV_KS_KEY_PASS) [ -z "${!k:-}" ] && export "$k=$v" ;;
    esac
  done < <(grep -E '^GV_KS(_ALIAS|_PASS|_KEY_PASS)?=' "$GV_SIGNING_ENV")
fi
if [ -z "${GV_KS:-}" ] || [ -z "${GV_KS_ALIAS:-}" ] || [ -z "${GV_KS_PASS:-}" ]; then
  echo "ERROR: falta la llave de firma privada." >&2
  echo "  Define GV_KS, GV_KS_ALIAS y GV_KS_PASS, o GV_SIGNING_ENV=/ruta/a/signing.env." >&2
  echo "  (No se firma con la llave debug pública: cualquiera podría publicar una actualización falsa.)" >&2
  exit 2
fi
[ -r "$GV_KS" ] || { echo "ERROR: no se puede leer el keystore $GV_KS" >&2; exit 2; }
GV_KS_KEY_PASS=${GV_KS_KEY_PASS:-$GV_KS_PASS}

WORK=$(mktemp -d /tmp/gv-apk.XXXXXX)
trap 'rm -rf "$WORK"' EXIT

echo "== 1. Interfaz: sincronizar assets/ desde ../web (misma fuente)"
mkdir -p assets
for f in index.html app.css temas.css disenos.css logica.js app.js datos.js icon.svg; do cp "../web/$f" "assets/$f"; done
cp ../LICENSE assets/LICENSE.txt   # copia de la GPL-3.0 dentro de la APK

echo "== 2. Pruebas del núcleo de datos en el host"
./tests/run.sh | tail -1

echo "== 3. javac"
mkdir -p "$WORK/cls"
javac -encoding UTF-8 --release 8 -Xlint:-options -nowarn -cp "$TOOLS/android.jar" -d "$WORK/cls" $(find src -name '*.java')

echo "== 4. dex"
(cd "$WORK/cls" && zip -qr ../c.jar .)
"$TOOLS/dex-tools-2.1/d2j-jar2dex.sh" -f -o "$WORK/classes.dex" "$WORK/c.jar" >/dev/null

echo "== 5. smali"
mkdir -p "$WORK/d"
cp "$WORK/classes.dex" "$WORK/d/"
(cd "$WORK/d" && zip -q ../dummy.apk classes.dex)
java -jar "$TOOLS/apktool.jar" d -f -r "$WORK/dummy.apk" -o "$WORK/dd" >/dev/null

echo "== 6. proyecto apktool"
P="$WORK/proj"
mkdir -p "$P"
cp AndroidManifest.xml "$P/"
cp -r res "$P/res"
cp -r assets "$P/assets"
cp -r "$WORK/dd/smali" "$P/smali"
cat > "$P/apktool.yml" <<YML
version: 2.10.0
apkFileName: app.apk
isFrameworkApk: false
usesFramework:
  ids:
  - 1
sdkInfo:
  minSdkVersion: 21
  targetSdkVersion: 34
packageInfo:
  forcedPackageId: 127
versionInfo:
  versionCode: 29
  versionName: $VERSION
resourcesAreCompressed: false
doNotCompress:
- resources.arsc
YML

echo "== 7. apktool b"
java -jar "$TOOLS/apktool.jar" b "$P" -o "$WORK/unsigned.apk"
test -f "$WORK/unsigned.apk" || { echo "ERROR: apktool no generó la APK"; exit 1; }

echo "== 8. firma (llave privada: $GV_KS_ALIAS)"
java -jar "$TOOLS/uber-apk-signer.jar" -a "$WORK/unsigned.apk" -o "$WORK/signed" \
  --ks "$GV_KS" --ksAlias "$GV_KS_ALIAS" --ksPass "$GV_KS_PASS" --ksKeyPass "$GV_KS_KEY_PASS" >"$WORK/firma.txt" 2>&1 \
  || { echo "ERROR: la firma falló (revisa el keystore, el alias y las claves)" >&2; exit 3; }
FIRMADA=$(ls "$WORK"/signed/*.apk 2>/dev/null | head -1)
[ -n "$FIRMADA" ] || { echo "ERROR: uber-apk-signer no generó la APK firmada" >&2; exit 3; }
if grep -qi 'debug' "$WORK/firma.txt" && grep -qi 'androiddebugkey' "$WORK/firma.txt"; then
  echo "ERROR: la APK quedó firmada con una llave debug" >&2; exit 3
fi
mkdir -p "$OUT"
cp "$FIRMADA" "$OUT/GlucoVista-$VERSION.apk"
echo "Listo: $OUT/GlucoVista-$VERSION.apk"
