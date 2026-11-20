#!/bin/bash
# Construye GlucoVista-2.0.0.apk sin Gradle (ver TOOLING del proyecto):
# javac -> dx (dex2jar) -> smali (apktool) -> apktool b -> uber-apk-signer.
# Variables opcionales: TOOLS (carpeta de herramientas), OUT (carpeta de salida).
set -euo pipefail
cd "$(dirname "$0")"
HERE=$(pwd)
TOOLS=${TOOLS:-/home/claude/tools}
OUT=${OUT:-$HERE/../builds}
VERSION=2.2.0
WORK=$(mktemp -d /tmp/gv-apk.XXXXXX)
trap 'rm -rf "$WORK"' EXIT

echo "== 1. Interfaz: sincronizar assets/ desde ../web (misma fuente)"
mkdir -p assets
for f in index.html app.css temas.css logica.js app.js datos.js icon.svg; do cp "../web/$f" "assets/$f"; done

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
  versionCode: 22
  versionName: $VERSION
resourcesAreCompressed: false
doNotCompress:
- resources.arsc
YML

echo "== 7. apktool b"
java -jar "$TOOLS/apktool.jar" b "$P" -o "$WORK/unsigned.apk"
test -f "$WORK/unsigned.apk" || { echo "ERROR: apktool no generó la APK"; exit 1; }

echo "== 8. firma (llave debug de uber-apk-signer)"
java -jar "$TOOLS/uber-apk-signer.jar" -a "$WORK/unsigned.apk" -o "$WORK/signed" >/dev/null
mkdir -p "$OUT"
cp "$(ls "$WORK"/signed/*.apk | head -1)" "$OUT/GlucoVista-$VERSION.apk"
echo "Listo: $OUT/GlucoVista-$VERSION.apk"
