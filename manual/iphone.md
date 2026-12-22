# App para iPhone (en preparación)

La app de iPhone usa **la misma interfaz** que Android (`web/`) dentro de la app, y un núcleo en
Swift (`ios/GlucoCore`) que lee LibreLinkUp y Nightscout con las mismas reglas que la app Android:
dato viejo, rangos, historial apagado por defecto, Familia y secretos que nunca vuelven a la pantalla.

**Estado:** el código está listo y se prueba en cada cambio, pero todavía no se ha instalado en
un iPhone real. La primera versión es para probarla en familia por TestFlight.

## Qué trae y qué no

| Trae | Todavía no |
|---|---|
| Pantalla principal, gráfico, menú, Ajustes, Apariencia (todos los estilos) | Alertas con sonido (iPhone no deja consultar cada minuto con la app cerrada; la app oficial LibreLinkUp ya avisa) |
| Resumen del día, Cómo fue la noche, Sensor y bomba, Familia, Modo velador, Historial guardado | Ventana flotante y miniatura (no existen en iPhone) |
| Widgets de pantalla de inicio (chico y mediano con gráfico) | Apple TV |
| Widgets de pantalla bloqueada (círculo, rectángulo y línea) | Actualización desde GitHub: en iPhone actualiza TestFlight o la App Store |

La pantalla no se apaga mientras GlucoVista está abierta, igual que en Android.

## Privacidad en el iPhone

- **Correo, contraseña, dirección y token de Nightscout, sesión de LibreLinkUp y Familia:** en el
  Llavero del iPhone, solo en este equipo (no pasan a copias de iCloud). El widget los lee del mismo
  Llavero para consultar con el teléfono bloqueado.
- **Historial guardado** (apagado por defecto): en un archivo cifrado por iOS que no entra en las
  copias de iCloud.
- La interfaz no puede abrir páginas de internet: los enlaces se abren en Safari.

## Probar sin cuenta de Apple Developer (Sideloadly)

Para probar en un iPhone propio antes de tener la cuenta:

1. En GitHub → Actions → **iPhone**, abrir la última ejecución y descargar **GlucoVista-sin-firma**
   (un .zip con `GlucoVista-sin-firma.ipa`; se guarda 7 días).
2. Instalar **Sideloadly** (<https://sideloadly.io>) e iTunes de la web de Apple (no de la Microsoft Store).
3. Conectar el iPhone por cable, aceptar «Confiar en este computador», arrastrar el .ipa a Sideloadly,
   escribir un Apple ID y presionar Start.
4. En el iPhone: Ajustes → Privacidad y seguridad → **Modo de desarrollador** (activar y reiniciar), y
   Ajustes → General → VPN y gestión de dispositivos → confiar en el Apple ID.

Con un Apple ID gratuito la app deja de abrir a los **7 días** (se vuelve a instalar igual) y el widget
probablemente no muestre la glucosa: Apple no deja que una cuenta gratuita comparta datos entre la app
y el widget. La app sí funciona.

## Cómo llegar a TestFlight (una sola vez)

1. **Cuenta de Apple Developer** (unos 99 USD al año) en <https://developer.apple.com/programs/>.
2. En <https://developer.apple.com/account/resources/identifiers>:
   - registrar el identificador de la app `com.glucovista.app` con las capacidades **App Groups**
     y **Keychain Sharing**, y el del widget `com.glucovista.app.widget`;
   - crear el grupo `group.com.glucovista.app` y asignarlo a los dos.
   Si Apple dice que `com.glucovista.app` ya existe, elegir otro y cambiarlo en `ios/project.yml`
   (`GV_BUNDLE` y `GV_APP_GROUP`).
3. En App Store Connect (<https://appstoreconnect.apple.com>) crear la app «GlucoVista» con ese
   identificador.
4. En App Store Connect → Usuarios y acceso → Integraciones → Claves, crear una clave con rol
   **App Manager** y descargar el archivo `AuthKey_XXXX.p8` (se descarga una sola vez).
5. En GitHub → Settings → Secrets and variables → Actions, crear los secretos:
   `APPLE_TEAM_ID`, `ASC_KEY_ID`, `ASC_ISSUER_ID` y `ASC_KEY_P8_BASE64`
   (el archivo .p8 en base64: `base64 -w0 AuthKey_XXXX.p8`). Crear también el entorno
   **testflight** (Settings → Environments) y, si se quiere, exigir aprobación para usarlo.

## Publicar una versión de prueba

GitHub → Actions → **iPhone** → *Run workflow* → marcar **Subir a TestFlight**. Compila en un Mac
de GitHub, firma con la cuenta y sube la versión. Unos minutos después aparece en TestFlight:

- **Familia:** App Store Connect → TestFlight → Pruebas internas, agregar a las personas (hasta 100
  con cuenta en el equipo). Instalan la app **TestFlight** y aceptan la invitación.
- **Otras familias:** Pruebas externas → crear un grupo y un enlace público (hasta 10.000 personas).
  La primera vez Apple revisa la versión (uno o dos días). Cada versión dura 90 días.

## Desarrollo

```bash
# Núcleo en Swift (también corre en Linux con el compilador de swift.org)
cd ios/GlucoCore && swift test
# Proyecto de Xcode (en un Mac)
brew install xcodegen && cd ios && xcodegen generate && open GlucoVista.xcodeproj
# La interfaz tal como la ve el iPhone (puente por prompt), en Chrome headless
python tests/ui/iphone.py /tmp/capturas-iphone
```

| Carpeta | Contenido |
|---|---|
| `ios/GlucoCore` | Núcleo sin UIKit: LibreLinkUp, Nightscout, ajustes, historial, Familia, textos del widget y el puente con la interfaz. Sus pruebas usan los mismos archivos de ejemplo que las de Android (`android/tests/fixtures`) |
| `ios/App` | La app: un WKWebView con `web/` y el puente `prompt("gv:{…}")` |
| `ios/Widget` | Widgets de WidgetKit |
| `ios/Shared` | Llavero, grupo de la app y archivo del historial (app y widget) |
| `.github/workflows/ios.yml` | Pruebas y compilación en cada cambio; TestFlight a mano |

[← Volver a la documentación](README.md)
