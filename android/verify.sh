#!/bin/bash
# Verificación estática de la APK (no hay emulador): manifiesto, recursos, assets y puente JS.
set -uo pipefail
cd "$(dirname "$0")"
TOOLS=${TOOLS:-/home/claude/tools}
APK=${1:-../builds/GlucoVista-2.6.0.apk}
# Huella SHA-256 del certificado de la llave privada del dueño (publicada en el README).
CERT_ESPERADO=9661017c5363eab4b7ac92febdf9e16ffa5ce709f2a3f3ba7dae7a521f1bfa10
# Llave debug pública incluida en uber-apk-signer: NUNCA debe firmar una versión publicada.
CERT_DEBUG_PREFIJO=1e08a903
W=$(mktemp -d /tmp/gv-verif.XXXXXX)
trap 'rm -rf "$W"' EXIT
fallas=0
ok()  { echo "  ok    $1"; }
mal() { echo "  FALLA $1"; fallas=$((fallas+1)); }
tiene() { if grep -q -- "$2" "$1"; then ok "$3"; else mal "$3"; fi; }

java -jar "$TOOLS/uber-apk-signer.jar" -a "$APK" --onlyVerify --verbose >"$W/firma.txt" 2>&1 && ok "firma válida" || mal "firma"
grep -q 'signature verified \[v1, v2, v3\]' "$W/firma.txt" && ok "esquemas de firma v1, v2 y v3" || mal "esquemas de firma"
CERT=$(grep -oE 'SHA256: [0-9a-f]{64}' "$W/firma.txt" | head -1 | cut -d' ' -f2)
case "$CERT" in
  "$CERT_DEBUG_PREFIJO"*) mal "firmada con la llave DEBUG pública de uber-apk-signer ($CERT)" ;;
  "$CERT_ESPERADO") ok "certificado del dueño (SHA-256 96:61:01:7C:…:1F:1B:FA:10)" ;;
  *) mal "certificado inesperado: ${CERT:-no encontrado}" ;;
esac
java -jar "$TOOLS/apktool.jar" d -f "$APK" -o "$W/dec" >/dev/null 2>&1 || { mal "apktool d"; exit 1; }
M="$W/dec/AndroidManifest.xml"
Y="$W/dec/apktool.yml"
echo "Manifiesto:"
tiene "$M" 'package="com.glucovista.app"' "paquete com.glucovista.app"
tiene "$Y" "versionCode: 30" "versionCode 30"
tiene "$Y" "versionName: 2.6.0" "versionName 2.6.0"
# El número que muestra la interfaz (Acerca de) debe ser el mismo de la APK
V=$(sed -n 's/^VERSION=//p' build.sh)
tiene "$W/dec/assets/app.js" "var VERSION = '$V';" "Acerca de muestra la versión $V (app.js)"
tiene ../web/datos.js "version: '$V'" "versión $V también en el modo navegador (datos.js)"
tiene src/com/glucovista/app/Gluco.java "VERSION = \"$V\"" "versión $V en Gluco.java"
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
for w in WidgetChico WidgetGrafico; do
  grep -A1 "com.glucovista.app.$w\"" "$M" | grep -q 'android:exported="false"' && ok "widget $w (no exportado)" || mal "widget $w"
done
[ -f "$W/dec/res/layout/widget.xml" ] && [ -f "$W/dec/res/xml/widget_chico.xml" ] && [ -f "$W/dec/res/xml/widget_grafico.xml" ] && ok "recursos de los widgets" || mal "faltan recursos de los widgets"
echo "Seguridad (2.3.0):"
tiene "$M" 'android:allowBackup="false"' "allowBackup=false"
tiene "$M" 'android:dataExtractionRules="@xml/reglas_respaldo"' "dataExtractionRules (Android 12+)"
tiene "$M" 'android:fullBackupContent="@xml/respaldo_legado"' "fullBackupContent (Android 6–11)"
tiene "$M" 'android:networkSecurityConfig="@xml/seguridad_red"' "networkSecurityConfig"
if grep -q 'usesCleartextTraffic' "$M"; then mal "usesCleartextTraffic global (usar networkSecurityConfig)"; else ok "sin usesCleartextTraffic global"; fi
tiene "$M" 'android:taskAffinity=""' "taskAffinity vacío (StrandHogg)"
for x in reglas_respaldo respaldo_legado; do
  f="$W/dec/res/xml/$x.xml"
  if [ -f "$f" ] && grep -q 'domain="sharedpref"' "$f" && grep -q '<exclude' "$f"; then ok "$x.xml excluye las preferencias"; else mal "$x.xml"; fi
done
f="$W/dec/res/xml/seguridad_red.xml"
if [ -f "$f" ] && grep -q 'certificates src="system"' "$f" && ! grep -q 'src="user"' "$f"; then ok "solo CA del sistema (sin CA de usuario)"; else mal "seguridad_red.xml"; fi
for r in AlertActionReceiver AlertAlarmReceiver; do
  if grep -A3 "com.glucovista.app.$r" "$M" | grep -q 'android:exported="false"'; then ok "receptor $r no exportado"; else mal "receptor $r exportado"; fi
done
for sv in OverlayService GlucoseNotificationService; do
  if grep -A3 "com.glucovista.app.$sv" "$M" | grep -q 'android:exported="false"'; then ok "servicio $sv no exportado"; else mal "servicio $sv exportado"; fi
done
SM="$W/dec/smali"
if grep -rq 'Landroid/util/Log;' "$SM"; then mal "hay llamadas a android.util.Log (riesgo de secretos en logs)"; else ok "sin android.util.Log (ningún secreto en logs)"; fi
if grep -rqE 'printStackTrace|Ljava/lang/System;->out' "$SM"; then mal "printStackTrace/System.out en el código"; else ok "sin printStackTrace ni System.out"; fi
USA_WL=$(grep -rl 'newWakeLock' "$SM" | wc -l)
if grep -q 'android.permission.WAKE_LOCK"' "$M"; then
  [ "$USA_WL" -gt 0 ] && ok "WAKE_LOCK declarado y usado ($USA_WL clase)" || mal "WAKE_LOCK declarado pero sin uso"
else
  [ "$USA_WL" -eq 0 ] && ok "sin WAKE_LOCK ni wakelocks" || mal "usa wakelocks sin declarar WAKE_LOCK"
fi
grep -q 'AndroidKeyStore' "$SM/com/glucovista/app/KeystoreBox.smali" && ok "credenciales cifradas con AndroidKeyStore" || mal "KeystoreBox sin AndroidKeyStore"
grep -q 'AES/GCM/NoPadding' "$SM/com/glucovista/app/KeystoreBox.smali" && ok "AES-GCM" || mal "sin AES-GCM"
grep -rq 'JSON demasiado anidado' "$SM/com/glucovista/app/" && ok "JSON con profundidad máxima (H-05)" || mal "JSON sin límite de profundidad"
grep -rq 'Plazo total agotado' "$SM/com/glucovista/app/" && ok "HTTP con plazo total (H-06)" || mal "HTTP sin plazo total"
grep -q 'HmacSHA256' "$SM/com/glucovista/app/Hash.smali" && ok "huella de sesión con HMAC (H-11)" || mal "sin HMAC"
grep -q 'system:' "$SM/com/glucovista/app/RedSegura.smali" && ok "ExtraRoots solo con raíces system: (H-13)" || mal "RedSegura"
grep -q 'Content-Security-Policy' "$W/dec/assets/index.html" && grep -q "default-src 'none'" "$W/dec/assets/index.html" && ok "CSP en index.html (I-01)" || mal "falta la CSP"
if git -C .. ls-files | grep -Eq '\.(jks|keystore)$|signing\.env'; then mal "hay llaves de firma en el repositorio"; else ok "ninguna llave de firma en el repositorio"; fi
echo "Actualizaciones (2.4.0):"
tiene "$M" 'android.permission.REQUEST_INSTALL_PACKAGES"' "permiso REQUEST_INSTALL_PACKAGES"
if grep -A3 "com.glucovista.app.InstallStatusReceiver" "$M" | grep -q 'android:exported="false"'; then ok "receptor InstallStatusReceiver no exportado"; else mal "InstallStatusReceiver exportado o ausente"; fi
SA="$SM/com/glucovista/app/Actualizacion.smali"
grep -q '"hleivac/glucovista"' "$SA" && ok "repositorio hleivac/glucovista" || mal "constante REPO incorrecta"
grep -q '"https://api.github.com/repos/hleivac/glucovista/releases/latest"' "$SA" && ok "endpoint releases/latest" || mal "endpoint incorrecto"
if [ "$(grep -rl 'hleivac/glucovista' "$SM" | wc -l)" = 1 ]; then ok "el repositorio está definido en una sola clase"; else mal "el repositorio aparece en más de una clase"; fi
for h in api.github.com github.com objects.githubusercontent.com release-assets.githubusercontent.com; do
  grep -q "\"$h\"" "$SA" && ok "  host permitido $h" || mal "  falta el host $h"
done
if grep -qiE 'Authorization|Bearer|ghp_|github_pat_' "$SM/com/glucovista/app/Actualizador.smali" "$SA"; then mal "credenciales en el código de actualizaciones"; else ok "sin credenciales en el código de actualizaciones"; fi
grep -q 'setInstanceFollowRedirects' "$SM/com/glucovista/app/Actualizador.smali" && ok "redirecciones manuales verificadas" || mal "redirecciones"
echo "Recursos y assets:"
for f in index.html app.css temas.css disenos.css logica.js app.js datos.js icon.svg; do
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
for m in getConfig saveConfig requestReading testConfig getPlatform enterMiniMode openOverlaySettings setNotification exitApp uiGet uiSet getAlertState snoozeAlerts resumeAlerts acknowledgeAlerts testAlertSound stopAlertSound pickSystemSound forgetAccount finishFirstUse openNotificationSettings checkUpdate getUpdateState downloadUpdate cancelUpdate installUpdate openInstallSettings; do
  awk -v m="$m" '$0 ~ "^.method public .*"m"\\(" {f=1} f && /JavascriptInterface/ {print "si"; exit} f && /^.end method/ {exit}' "$S" | grep -q si && ok "  $m" || mal "  $m sin anotación"
done
cmp -s "$W/dec/assets/LICENSE.txt" ../LICENSE && ok "LICENSE.txt (GPL-3.0) incluida en la APK" || mal "falta LICENSE.txt en la APK"
[ -f "$W/dec/assets/certs/isrg-root-x1.pem" ] && ok "raíces ISRG para Android < 7.1" || mal "faltan assets/certs"
for c in MiniPolicy StartPolicy Tonal VentanaFlotante ExtraRoots Apariencia SecretKeyValue KeystoreBox AlertEngine AlertManager AlertSound ToneSynth AlertActionReceiver AlertAlarmReceiver RedSegura Actualizacion Actualizador InstallStatusReceiver; do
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
# El desenfoque (backdrop-filter) solo se permite dentro de @supports (...backdrop-filter...) { }: los motores
# viejos ignoran el bloque entero y quedan con el velo opaco. Se quita ese bloque antes de revisar; fuera de él
# backdrop-filter sigue prohibido.
mkdir -p "$W/css"
for f in app.css temas.css disenos.css; do
  perl -0pe 's#\@supports[^{]*backdrop-filter[^{]*(\{(?:[^{}]++|(?1))*\})##g' "../web/$f" > "$W/css/$f"
done
DOI=$(cd "$W/css" && "$NODE_DIR/node_modules/.bin/doiuse" --browsers "Chrome 37" --ignore "css-overflow,css-appearance,font-family-system-ui,prefers-reduced-motion" app.css temas.css disenos.css 2>&1)
if [ -z "$DOI" ]; then ok "CSS: doiuse sin problemas para Chrome 37"; else mal "CSS: doiuse reporta problemas"; echo "$DOI" | head -20; fi
perl -0pe 's{/\*.*?\*/}{}gs' "$W/css/app.css" "$W/css/temas.css" "$W/css/disenos.css" > "$W/css-sin-comentarios.css"
if grep -nE 'var\(|display:\s*(-webkit-)?grid|[^-]gap:|:focus-visible|(^|[ ;{])inset:|aspect-ratio|color-mix|backdrop-filter|:has\(|@container|clamp\(|[^a-z-]min\(|[^a-z-]max\(|text-shadow|-webkit-text-stroke' "$W/css-sin-comentarios.css"; then
  mal "CSS con funciones posteriores a Chrome 37 (lista de arriba)"
else ok "CSS sin var(), grid, gap, :focus-visible, inset, aspect-ratio, color-mix, backdrop-filter (fuera de @supports), :has, clamp/min/max ni brillos"; fi
echo "Temas y personalización:"
TAM=$(stat -c %s ../web/temas.css)
if [ "$TAM" -le 163840 ]; then ok "temas.css generado: $((TAM / 1024)) KB (límite 160 KB)"; else mal "temas.css demasiado grande: $((TAM / 1024)) KB"; fi
REGEN=$(mktemp -d)
cp ../web/temas.css "$REGEN/antes.css"
cp tests/fixtures/tonos.json "$REGEN/tonos.json"
node ../web/tools/generar_temas.js >/dev/null && cmp -s ../web/temas.css "$REGEN/antes.css" && ok "temas.css al día con logica.js" || mal "temas.css no coincide con el generador (ejecuta web/tools/generar_temas.js)"
cmp -s tests/fixtures/tonos.json "$REGEN/tonos.json" && ok "archivo de control de tonos y ventana flotante al día (Java = web)" || mal "tonos.json desactualizado (ejecuta web/tools/generar_temas.js)"
rm -rf "$REGEN"
if node ../tests/temas/probar.js > "$W/temas.txt" 2>&1; then ok "$(grep -E '^contraste' "$W/temas.txt" | cut -c1-60)…; $(tail -1 "$W/temas.txt")"; else mal "pruebas de temas"; tail -15 "$W/temas.txt"; fi
if TZ=America/Santiago node ../tests/resumen/probar.js > "$W/resumen.txt" 2>&1; then ok "resúmenes: $(tail -1 "$W/resumen.txt")"; else mal "pruebas de resúmenes"; tail -15 "$W/resumen.txt"; fi
echo "Sin librerías externas:"
if find "$W/dec/smali" -type d | grep -Eq 'androidx|capacitor|cordova|android/support'; then mal "hay librerías externas"; else ok "solo com/glucovista/app"; fi
echo
[ $fallas = 0 ] && echo "VERIFICACIÓN OK" || echo "VERIFICACIÓN CON $fallas FALLAS"
exit $fallas
