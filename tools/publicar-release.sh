#!/bin/bash
# Publica una versión de GlucoVista en GitHub Releases con el formato que la app entiende:
#   etiqueta vX.Y.Z + assets GlucoVista-X.Y.Z.apk y glucovista-version.json
# Sube además GlucoVista.apk, la misma APK con nombre fijo: de ella dependen el enlace
#   releases/latest/download/GlucoVista.apk y el código de Downloader. No quitarla.
# Uso:
#   tools/publicar-release.sh X.Y.Z [--dry-run]
# Toma builds/GlucoVista-X.Y.Z.apk (o la compila con android/build.sh, que necesita la llave
# privada: GV_SIGNING_ENV=/ruta/privada/signing.env). Con --dry-run solo genera los archivos en
# builds/release-X.Y.Z/ y muestra el comando de publicación, sin tocar GitHub.
set -euo pipefail
cd "$(dirname "$0")/.."
RAIZ=$(pwd)

VERSION=${1:-}
SECO=0
[ "${2:-}" = "--dry-run" ] && SECO=1
[ "${1:-}" = "--dry-run" ] && { echo "Uso: tools/publicar-release.sh X.Y.Z [--dry-run]" >&2; exit 2; }
if ! [[ "$VERSION" =~ ^[0-9]{1,4}\.[0-9]{1,4}\.[0-9]{1,4}$ ]]; then
  echo "Uso: tools/publicar-release.sh X.Y.Z [--dry-run]" >&2; exit 2
fi

# Repositorio: el mismo que consulta la app (una sola fuente de verdad).
REPO=$(grep -oE 'REPO = "[^"]+"' android/src/com/glucovista/app/Actualizacion.java | cut -d'"' -f2)
[ -n "$REPO" ] || { echo "ERROR: no encontré la constante REPO en Actualizacion.java" >&2; exit 2; }

APK="builds/GlucoVista-$VERSION.apk"
if [ ! -f "$APK" ]; then
  V_BUILD=$(grep -oE '^VERSION=[0-9.]+' android/build.sh | cut -d= -f2)
  [ "$V_BUILD" = "$VERSION" ] || { echo "ERROR: falta $APK y android/build.sh compila la $V_BUILD, no la $VERSION" >&2; exit 2; }
  echo "== Compilando $APK"
  android/build.sh
fi

echo "== Verificando la APK (android/verify.sh)"
android/verify.sh "$RAIZ/$APK" > /tmp/gv-verify-$$.txt 2>&1 || { tail -20 /tmp/gv-verify-$$.txt; echo "ERROR: verify.sh falló: no se publica" >&2; exit 3; }
rm -f /tmp/gv-verify-$$.txt

VCODE=$(grep -oE 'android:versionCode="[0-9]+"' android/AndroidManifest.xml | grep -oE '[0-9]+')
VNAME=$(grep -oE 'android:versionName="[^"]+"' android/AndroidManifest.xml | cut -d'"' -f2)
MINSDK=$(grep -oE 'minSdkVersion: [0-9]+' android/build.sh | grep -oE '[0-9]+')
[ "$VNAME" = "$VERSION" ] || { echo "ERROR: el manifiesto dice $VNAME, no $VERSION" >&2; exit 2; }
SHA=$(sha256sum "$APK" | cut -d' ' -f1)
SIZE=$(stat -c %s "$APK")
[ "$SIZE" -le $((25 * 1024 * 1024)) ] || { echo "ERROR: la APK supera 25 MB (límite de la app)" >&2; exit 2; }
CERT=$(keytool -printcert -jarfile "$APK" 2>/dev/null | grep -m1 -E '^\s*SHA256:' | sed -E 's/.*SHA256:\s*//; s/://g' | tr 'A-F' 'a-f')
ESPERADO=$(grep -oE '^CERT_ESPERADO=[0-9a-f]{64}' android/verify.sh | cut -d= -f2)
[[ "$CERT" =~ ^[0-9a-f]{64}$ ]] || { echo "ERROR: no pude leer el certificado de la APK" >&2; exit 3; }
[ "$CERT" = "$ESPERADO" ] || { echo "ERROR: la APK no está firmada con la llave del proyecto ($CERT)" >&2; exit 3; }

# Notas: la sección "## X.Y.Z" de CHANGELOG.md (hasta la siguiente "## ")
NOTAS=$(awk -v v="## $VERSION" '$0 == v {f=1; next} f && /^## / {exit} f {print}' CHANGELOG.md | sed -e '/^\s*$/d')
[ -n "$NOTAS" ] || { echo "ERROR: falta la sección «## $VERSION» en CHANGELOG.md" >&2; exit 2; }

OUT="builds/release-$VERSION"
rm -rf "$OUT"
mkdir -p "$OUT"
cp "$APK" "$OUT/"
cp "$APK" "$OUT/GlucoVista.apk"   # nombre fijo para el enlace permanente
printf '%s\n' "$NOTAS" > "$OUT/notas.md"
python3 - "$OUT/glucovista-version.json" "$VCODE" "$VERSION" "GlucoVista-$VERSION.apk" "$SHA" "$SIZE" "$MINSDK" "$CERT" "$OUT/notas.md" <<'PY'
import json, sys
salida, vcode, vname, apk, sha, size, minsdk, cert, notas = sys.argv[1:]
texto = open(notas, encoding='utf-8').read().strip()
datos = {"versionCode": int(vcode), "versionName": vname, "apk": apk, "sha256": sha, "size": int(size),
         "minSdk": int(minsdk), "certSha256": cert, "notas": texto[:1500]}
open(salida, 'w', encoding='utf-8').write(json.dumps(datos, ensure_ascii=False, indent=1) + "\n")
PY

echo "== Archivos en $OUT"
ls -l "$OUT"
cat "$OUT/glucovista-version.json"
CMD=(gh release create "v$VERSION" "$OUT/GlucoVista-$VERSION.apk" "$OUT/GlucoVista.apk" "$OUT/glucovista-version.json"
     --repo "$REPO" --title "GlucoVista $VERSION" --notes-file "$OUT/notas.md")
if [ $SECO = 1 ]; then
  echo "== --dry-run: no se publicó nada. Comando:"
  printf ' %q' "${CMD[@]}"; echo
  exit 0
fi
"${CMD[@]}"
echo "Publicada: https://github.com/$REPO/releases/tag/v$VERSION"
