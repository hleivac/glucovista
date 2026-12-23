# Desarrollo

## Compatibilidad con equipos antiguos

- **Android 5.0 o superior** (minSdk 21), en teléfonos, tablets y TV.
- **Funciona aunque el WebView del equipo no esté actualizado**: la interfaz está hecha para el WebView de fábrica de Android 5.0 (Chromium 37), con JavaScript ES5 y CSS sin funciones modernas. Esto se comprueba en cada compilación (`android/verify.sh`).
- Pensada para equipos lentos: sin desenfoques ni brillos, pocas sombras y sin animaciones continuas. Solo hay una consulta de datos por minuto y el reloj se actualiza una vez por minuto.
- En Android 5.0–7.0 la app incluye las raíces de certificados ISRG (Let's Encrypt), que esos equipos no traen, para poder abrir sitios Nightscout modernos sin desactivar la validación HTTPS.

## Compilar desde el código

| Qué | Comando | Notas |
|---|---|---|
| APK | `GV_SIGNING_ENV=/ruta/privada/signing.env android/build.sh` | javac → dex → smali → apktool → firma con la llave privada (sin Gradle). La llave **no** está en el repositorio: se indica con `GV_KS`, `GV_KS_ALIAS` y `GV_KS_PASS` o con un archivo `signing.env` fuera del repo; sin ella el script se detiene (nunca firma con una llave debug) |
| Verificar la APK | `android/verify.sh` | firma (huella del dueño, no la llave debug), manifiesto, permisos, PiP/TV, respaldos excluidos, receptores no exportados, sin `Log`, WAKE_LOCK solo si se usa, CSP, assets idénticos a `web/`, anotaciones del puente y compatibilidad con Chromium 37 (acorn ES5, revisión de APIs y doiuse; instala esas herramientas con npm la primera vez) |
| Temas de color | `node web/tools/generar_temas.js` | genera `web/temas.css` (clases estáticas por estilo, modo, contraste, paleta y rango) con `web/logica.js`, la misma lógica que usa la interfaz |
| Pruebas de temas | `node tests/temas/probar.js` | contraste de todas las combinaciones (AA; AAA con alto contraste), código de tema, unidades y modo automático |
| Pruebas del cliente de datos | `android/tests/run.sh` | Java en el host contra respuestas JSON de ejemplo: lecturas, cifrado de credenciales, alertas y regresión de la revisión de seguridad (`reg*`) |
| Pruebas de la interfaz | `python3 tests/ui/capturas.py` | Chrome headless + Playwright con un puente simulado; guarda capturas (incluye lectura inválida, intento de XSS con la CSP activa, aviso de `http://` y «Olvidar cuenta») |
| Navegación sin menú | `python3 tests/ui/navegacion.py` | gestos del teléfono (deslizar, bordes, gesto corto, deslizar hacia abajo para actualizar), lámpara, toque en el sensor y pestañas de la TV con el control |
| Imagen de perfil | `python3 tests/ui/avatares.py` | elegir, cambiar y quitar el avatar, iniciales en Familia, elegir para otra persona, nada de nombres en claro en lo guardado, selector con el control de la TV |
| Capturas del README | `python3 tests/ui/readme.py` | regenera `manual/img` (salvo las fotos de la ventana flotante en un TV real) con datos DEMO y Brisa noche; usar la fuente Roboto |
| Firmware ESP32 | `esp32/build.sh` | arduino-cli + núcleo ESP32 2.0.17; genera los dos `.bin` |
| Pruebas del firmware | `esp32/tests/extraer_y_probar.sh` | funciones puras del firmware con g++ en el host: fechas, antigüedad, validaciones del portal, red local, Nightscout y flechas |

| Publicar una versión | `tools/publicar-release.sh X.Y.Z [--dry-run]` | ver abajo |

La interfaz es **una sola**: `web/` es la fuente y `android/build.sh` la copia a `android/assets/`. Todo el acceso a datos pasa por `web/datos.js`.

## Publicar una versión (GitHub Releases)

La app busca actualizaciones en `https://api.github.com/repos/hleivac/glucovista/releases/latest` (constante `Actualizacion.REPO`, la única que define el repositorio). Cada versión publicada debe tener:

- Etiqueta `vX.Y.Z` (no borrador ni prerelease).
- Asset `GlucoVista-X.Y.Z.apk`, firmada con la llave privada del proyecto.
- Asset `glucovista-version.json`:

```json
{
 "versionCode": 28,
 "versionName": "2.5.0",
 "apk": "GlucoVista-2.5.0.apk",
 "sha256": "<SHA-256 de la APK>",
 "size": 281298,
 "minSdk": 21,
 "certSha256": "9661017c5363eab4b7ac92febdf9e16ffa5ce709f2a3f3ba7dae7a521f1bfa10",
 "notas": "Texto corto en español"
}
```

Pasos:

1. Sube la versión en `android/build.sh` y en el manifiesto, y agrega su sección `## X.Y.Z` a `CHANGELOG.md` (esas notas son las que muestra la app).
2. `GV_SIGNING_ENV=/ruta/privada/signing.env tools/publicar-release.sh X.Y.Z --dry-run`. Compila la APK si no está en `builds/`, pasa `android/verify.sh`, calcula SHA-256, tamaño y huella del certificado (debe ser la del proyecto) y deja la APK, su copia con nombre fijo `GlucoVista.apk` (la usan el enlace permanente de descarga y el código de Downloader), el JSON y las notas en `builds/release-X.Y.Z/` (carpeta ignorada por git). Muestra el comando `gh release create` sin ejecutarlo.
3. Revisa los archivos y ejecútalo sin `--dry-run` (necesita `gh` con sesión iniciada) para crear la release.

La app rechaza la descarga si no coincide cualquiera de estos puntos: SHA-256, nombre del paquete, versión más nueva que la instalada, certificado idéntico al de la app instalada y al de `certSha256`, y `minSdk`. Si el repositorio no es público o no tiene releases, la API responde 404 y la búsqueda automática no muestra nada.

## Estructura

```
README.md
android/   código Java propio (sin androidx ni frameworks), manifiesto, recursos, assets, build.sh, verify.sh, tests/
web/       interfaz compartida (index.html, app.css, temas.css, disenos.css, logica.js, app.js, datos.js), tools/ + manifest e íconos
esp32/     firmware completo, platformio.ini, README, build.sh, tests/ y bin/
tests/ui/  pruebas visuales de la interfaz
tests/compat/ revisión de compatibilidad del JS con Chromium 37
tests/temas/  pruebas de contraste, código de tema, unidades y modo automático
builds/    APK compiladas (no se versionan; se publican en GitHub Releases)
tools/     publicar-release.sh (publicación en GitHub Releases)
CHANGELOG.md  notas de cada versión (las muestra la app al ofrecer la actualización)
```

## iPhone

La app de iPhone está en `ios/`: la misma interfaz (`web/`) dentro de un WKWebView y un núcleo en Swift con las mismas reglas que el código Android. `web/datos.js` elige el puente de iPhone cuando la app define `window.GlucoVistaIOS`. Ver [iPhone](iphone.md) para compilar, probar y publicar en TestFlight.

## Apple TV

**No soportado.** Requiere una app nativa compilada en un Mac con las herramientas de Apple, fuera del alcance de este proyecto.

---
[← Volver al README](../README.md) · [Índice de la documentación](README.md)

