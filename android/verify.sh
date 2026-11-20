#!/bin/bash
# Verificación estática de la APK (no hay emulador): manifiesto, recursos, assets y puente JS.
set -uo pipefail
cd "$(dirname "$0")"
TOOLS=${TOOLS:-/home/claude/tools}
APK=${1:-../builds/GlucoVista-2.2.0.apk}
W=$(mktemp -d /tmp/gv-verif.XXXXXX)
trap 'rm -rf "$W"' EXIT
fallas=0
ok()  { echo "  ok    $1"; }
mal() { echo "  FALLA $1"; fallas=$((fallas+1)); }
tiene() { if grep -q -- "$2" "$1"; then ok "$3"; else mal "$3"; fi; }

java -jar "$TOOLS/uber-apk-signer.jar" -a "$APK" --onlyVerify >"$W/firma.txt" 2>&1 && ok "firma válida" || mal "firma"
java -jar "$TOOLS/apktool.jar" d -f "$APK" -o "$W/dec" >/dev/null 2>&1 || { mal "apktool d"; exit 1; }
M="$W/dec/AndroidManifest.xml"
Y="$W/dec/apktool.yml"
echo "Manifiesto:"
tiene "$M" 'package="com.glucovista.app"' "paquete com.glucovista.app"
tiene "$Y" "versionCode: 22" "versionCode 22"
tiene "$Y" "versionName: 2.2.0" "versionName 2.2.0"
tiene "$Y" "minSdkVersion: 21" "minSdk 21"
tiene "$Y" "targetSdkVersion: 34" "targetSdk 34"
for p in INTERNET SYSTEM_ALERT_WINDOW FOREGROUND_SERVICE FOREGROUND_SERVICE_SPECIAL_USE POST_NOTIFICATIONS RECEIVE_BOOT_COMPLETED; do
  tiene "$M" "android.permission.$p\"" "permiso $p"
done
tiene "$M" 'android.intent.category.LEANBACK_LAUNCHER' "LEANBACK_LAUNCHER"
tiene "$M" 'android:banner="@drawable/tv_banner"' "banner de TV"
tiene "$M" 'android:name="android.software.leanback" android:required="false"' "leanback no requerido"
tiene "$M" 'android:name="android.hardware.touchscreen" android:required="false"' "touchscreen no requerido"
tiene "$M" 'android:supportsPictureInPicture="true"' "PiP en la actividad"
tiene "$M" 'android:name="com.google.android.tv.pip.category" android:value="health"' "categoría PiP health"
tiene "$M" 'com.glucovista.app.OverlayService' "servicio ventana flotante"
tiene "$M" 'com.glucovista.app.GlucoseNotificationService' "servicio notificación"
[ "$(grep -c 'foregroundServiceType="specialUse"' "$M")" = 2 ] && ok "2 servicios specialUse" || mal "foregroundServiceType specialUse"
[ "$(grep -c 'PROPERTY_SPECIAL_USE_FGS_SUBTYPE' "$M")" = 2 ] && ok "propiedad FGS_SUBTYPE en ambos" || mal "PROPERTY_SPECIAL_USE_FGS_SUBTYPE"
tiene "$M" 'com.glucovista.app.BootReceiver' "receptor de arranque"
tiene "$M" 'android.intent.action.BOOT_COMPLETED' "BOOT_COMPLETED"
tiene "$M" 'android.intent.action.MY_PACKAGE_REPLACED' "MY_PACKAGE_REPLACED"
echo "Recursos y assets:"
for f in index.html app.css temas.css logica.js app.js datos.js icon.svg; do
  if cmp -s "$W/dec/assets/$f" "../web/$f"; then ok "assets/$f idéntico a web/$f"; else mal "assets/$f distinto de web/$f"; fi
done
[ -f "$W/dec/res/drawable-xhdpi/tv_banner.png" ] && ok "tv_banner.png" || mal "tv_banner.png"
grep -rq 'ic_launcher_background' "$W/dec/res/mipmap-anydpi-v26/ic_launcher.xml" && ok "ícono adaptativo" || mal "ícono adaptativo"
grep -q '#ff070a12' "$W/dec/res/values/colors.xml" && ok "fondo del ícono #070A12" || mal "fondo #070A12"
echo "Puente JS (@JavascriptInterface):"
S="$W/dec/smali/com/glucovista/app/JsBridge.smali"
total=$(grep -c '^.method public' "$S")
anot=$(grep -c 'Landroid/webkit/JavascriptInterface;' "$S")
# todos los métodos públicos salvo el constructor deben estar anotados
pub=$(grep '^.method public' "$S" | grep -vc 'constructor')
[ "$anot" = "$pub" ] && ok "$anot de $pub métodos públicos anotados" || mal "anotados $anot de $pub"
for m in getConfig saveConfig requestReading testConfig getPlatform enterMiniMode openOverlaySettings setNotification exitApp uiGet uiSet; do
  awk -v m="$m" '$0 ~ "^.method public .*"m"\\(" {f=1} f && /JavascriptInterface/ {print "si"; exit} f && /^.end method/ {exit}' "$S" | grep -q si && ok "  $m" || mal "  $m sin anotación"
done
[ -f "$W/dec/assets/certs/isrg-root-x1.pem" ] && ok "raíces ISRG para Android < 7.1" || mal "faltan assets/certs"
for c in MiniPolicy StartPolicy Tonal GlucoseViewScheme ExtraRoots Apariencia; do
  [ -f "$W/dec/smali/com/glucovista/app/$c.smali" ] && ok "clase $c" || mal "falta la clase $c"
done
echo "Compatibilidad con el WebView de Android 5.0 (Chromium 37):"
NODE_DIR=${GV_NODE_DIR:-$HOME/.cache/glucovista-verif}
if [ ! -x "$NODE_DIR/node_modules/.bin/doiuse" ] || [ ! -d "$NODE_DIR/node_modules/acorn" ]; then
  echo "  (instalando acorn y doiuse con npm en $NODE_DIR)"
  mkdir -p "$NODE_DIR" && (cd "$NODE_DIR" && { [ -f package.json ] || npm init -y >/dev/null; } && npm install --silent acorn@8 doiuse@6 postcss@8 >/dev/null 2>&1)
fi
if node ../tests/compat/revisar_compat.js "$NODE_DIR/node_modules/acorn" ../web/app.js ../web/datos.js ../web/logica.js; then ok "JS: ES5 y APIs de Chromium 37"; else mal "JS incompatible con Chromium 37"; fi
# doiuse: se ignoran solo avisos de soporte PARCIAL que no aplican a este CSS:
#  css-overflow (solo se usa overflow de un valor), css-appearance (se usa -webkit-appearance),
#  font-family-system-ui (system-ui es un respaldo dentro de la pila de fuentes) y
#  prefers-reduced-motion (mejora progresiva: los motores viejos ignoran el bloque).
DOI=$("$NODE_DIR/node_modules/.bin/doiuse" --browsers "Chrome 37" --ignore "css-overflow,css-appearance,font-family-system-ui,prefers-reduced-motion" ../web/app.css ../web/temas.css 2>&1)
if [ -z "$DOI" ]; then ok "CSS: doiuse sin problemas para Chrome 37"; else mal "CSS: doiuse reporta problemas"; echo "$DOI" | head -20; fi
perl -0pe 's{/\*.*?\*/}{}gs' ../web/app.css ../web/temas.css > "$W/css-sin-comentarios.css"
if grep -nE 'var\(|display:\s*(-webkit-)?grid|[^-]gap:|:focus-visible|(^|[ ;{])inset:|aspect-ratio|color-mix|backdrop-filter|:has\(|@container|clamp\(|[^a-z-]min\(|[^a-z-]max\(|text-shadow|-webkit-text-stroke' "$W/css-sin-comentarios.css"; then
  mal "CSS con funciones posteriores a Chrome 37 (lista de arriba)"
else ok "CSS sin var(), grid, gap, :focus-visible, inset, aspect-ratio, color-mix, backdrop-filter, :has, clamp/min/max ni brillos"; fi
echo "Temas y personalización:"
TAM=$(stat -c %s ../web/temas.css)
if [ "$TAM" -le 163840 ]; then ok "temas.css generado: $((TAM / 1024)) KB (límite 160 KB)"; else mal "temas.css demasiado grande: $((TAM / 1024)) KB"; fi
REGEN=$(mktemp -d)
cp ../web/temas.css "$REGEN/antes.css"
node ../web/tools/generar_temas.js >/dev/null && cmp -s ../web/temas.css "$REGEN/antes.css" && ok "temas.css al día con logica.js" || mal "temas.css no coincide con el generador (ejecuta web/tools/generar_temas.js)"
rm -rf "$REGEN"
if node ../tests/temas/probar.js > "$W/temas.txt" 2>&1; then ok "$(grep -E '^contraste' "$W/temas.txt" | cut -c1-60)…; $(tail -1 "$W/temas.txt")"; else mal "pruebas de temas"; tail -15 "$W/temas.txt"; fi
echo "Sin librerías externas:"
if find "$W/dec/smali" -type d | grep -Eq 'androidx|capacitor|cordova|android/support'; then mal "hay librerías externas"; else ok "solo com/glucovista/app"; fi
echo
[ $fallas = 0 ] && echo "VERIFICACIÓN OK" || echo "VERIFICACIÓN CON $fallas FALLAS"
exit $fallas
