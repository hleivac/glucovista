# GlucoVista 2.2.0

GlucoVista convierte un **TV Android**, un **teléfono o tablet viejo** o una **placa ESP32 con pantalla** en una pantalla de glucosa para la casa, para no tener que comprar un monitor caro. Muestra la última lectura del sensor continuo de un familiar (FreeStyle Libre vía **LibreLinkUp**, o **Nightscout**) en grande, para verla desde el otro lado de la pieza.

Es un proyecto personal y gratuito, sin publicidad ni analítica. La app solo se conecta al servidor de datos que tú configures.

> ## ⚠️ Aviso importante
> GlucoVista es una **herramienta secundaria de visualización, solo informativa**.
> **No es un dispositivo médico.** No tomes decisiones de tratamiento ni de dosis con ella: confirma siempre con el sensor, el lector o la app oficial.
> Los datos pueden llegar tarde, incompletos o no llegar. Cuando la última lectura tiene más minutos de los configurados (5 por defecto), la pantalla pasa a **«SIN DATOS RECIENTES»** y el número se ve tachado y en gris.

---

## Plataformas

| Equipo | Estado | Cómo |
|---|---|---|
| TV con Android TV / Google TV | ✅ | APK `builds/GlucoVista-2.2.0.apk` |
| Teléfono o tablet Android (**5.0 o superior**) | ✅ | La misma APK |
| ESP32 «Cheap Yellow Display» (ESP32-2432S028R) | ✅ | `esp32/bin/*.bin` |
| iPhone / navegador | 🕓 Próximamente | ver más abajo |
| Apple TV | ❌ No soportado | requiere una app nativa compilada en un Mac |

## Compatibilidad con equipos antiguos

- **Android 5.0 o superior** (minSdk 21), en teléfonos, tablets y TV.
- **Funciona aunque el WebView del equipo no esté actualizado**: la interfaz está hecha para el WebView de fábrica de Android 5.0 (Chromium 37), con JavaScript ES5 y CSS sin funciones modernas. Esto se comprueba en cada compilación (`android/verify.sh`).
- Pensada para equipos lentos: sin desenfoques ni brillos, pocas sombras y sin animaciones continuas. Solo hay una consulta de datos por minuto y el reloj se actualiza una vez por minuto.
- En Android 5.0–7.0 la app incluye las raíces de certificados ISRG (Let's Encrypt), que esos equipos no traen, para poder abrir sitios Nightscout modernos sin desactivar la validación HTTPS.

## Qué muestra

Interfaz en estilo **Material You** (Material 3, tema oscuro): el esquema de color completo cambia según el rango, como el color dinámico de Android: verde en rango, ámbar si está baja, rojo si es urgente baja, amarillo si está alta y violeta si es urgente alta. Con dato viejo pasa a gris neutro.

- **Valor enorme** en mg/dL con **flecha de tendencia** (LibreLinkUp tiene 5 flechas; Nightscout también flechas dobles).
- **Antigüedad** («ahora», «hace 3 min»), **estado del rango** con color **y texto**, nombre del paciente, hora actual y fuente (LibreLinkUp / Nightscout / **DEMO**).
- **Indicador de rango** (arco segmentado con marcador) y una tarjeta con la curva de las últimas 3 horas.
- **Gráfico** de 3, 6 o 12 horas con las franjas de rango y estadísticas (promedio, mínimo, máximo, % en rango, % bajo y % alto).
- **Sin datos recientes**: esquema gris, tarjeta rayada, número atenuado y tachado, y un letrero claro con hace cuánto llegó la última lectura. Si no se puede leer la hora de una lectura, se considera vieja.
- **Errores de red**: se conserva la última lectura válida (hasta que quede vieja) y aparece un aviso discreto.

Rangos por defecto (configurables): urgente baja ≤ 55 · baja < 70 · en rango · alta > 180 · urgente alta ≥ 250 mg/dL.

| Rango | Color |
|---|---|
| Urgente baja | rojo `#FF4D6A` |
| Baja | naranja `#FF9F45` |
| En rango | verde `#3DDC97` |
| Alta | amarillo `#FFD84D` |
| Urgente alta | violeta `#C48BFF` |
| Sin datos recientes | gris `#8C95A8` |

(Estos son los colores semilla; la interfaz deriva de ellos sus tonos Material You. El ESP32 usa los mismos colores.)

## Personalización (Menú → Apariencia)

Todo se ve en **vista previa en vivo** antes de guardar (se puede previsualizar cada rango y el estado sin datos) y se guarda en el equipo. La ventana flotante y la notificación respetan la paleta, el modo claro/oscuro, el alto contraste y las unidades.

- **Modo**: Oscuro, Claro o **Automático**. En Android 10 o superior, Automático sigue el modo oscuro del sistema y cambia en vivo. En Android 9 o anterior usa un horario: claro de 07:00 a 20:00, con horas editables.
- **Estilo**: **Material You** (tarjetas tonales con el color dinámico del rango) o **iPhone (iOS)**: títulos grandes, listas agrupadas con separadores finos, interruptores verdes, control segmentado, hojas con asa y barras sólidas. Ambos tienen versión clara y oscura y usan las fuentes del sistema (no se descarga nada).
- **Alto contraste** (se combina con cualquier estilo y modo): fondo negro o blanco puro, textos sin grises, bordes gruesos y foco aún más marcado; todos los textos superan 7:1. El dato viejo se sigue distinguiendo sin el rayado: tachado grueso, borde punteado y letrero.
- **Colores de los rangos**:
  - *Estándar*.
  - *Daltonismo*: basada en Okabe-Ito, apta para deuteranopía, protanopía y tritanopía. Además muestra un ícono en el chip: ⌄⌄ urgente baja, ⌄ baja, ○ en rango, ⌃ alta, ⌃⌃ urgente alta.
  - *Pastel*: colores suaves.
  - *Propia*: un color por rango desde muestras o un código #RRGGBB. Avisa si un color tiene poco contraste con el fondo o se parece demasiado a otro rango, y ajusta solo el tono del texto y de las tarjetas para que siempre se lea.

  El color dinámico de Material You se deriva de la paleta elegida.
- **Temas predefinidos** (un toque): Noche Material, Día Material, iPhone oscuro, iPhone claro, Alto contraste, Daltonismo y Velador (pastel y pantalla muy atenuada).
- **Compartir el tema**: un código corto (por ejemplo `GV1-MOE0AG-OU`) que copia estilo, modo, paleta (con los colores propios), contraste, tamaño y unidades a otro equipo. Antes de aplicarlo se revisa que esté completo y bien escrito.
- **Tamaño del número**: Automático, Grande (quita la columna lateral) o Enorme. El número nunca toca la flecha.
- **Unidades**: mg/dL o **mmol/L** (con un decimal y coma: 6,2). Los rangos se editan en la unidad elegida, pero se guardan en mg/dL sin perder exactitud.

## Fuentes de datos

- **LibreLinkUp**: usa una **cuenta de seguidor** (la que recibe la invitación del paciente desde la app LibreLink), **no** la cuenta principal del paciente. Si LibreLinkUp pide aceptar términos nuevos, abre una vez la app oficial LibreLinkUp con esa cuenta y acéptalos. La región puede quedar en «Automática / Global».
- **Nightscout**: la dirección de tu sitio (con o sin `https://`, con o sin `/` final) y, si lo usas, un token de solo lectura.
- **DEMO**: datos simulados, sin cuenta, con escenarios (en rango, baja, urgente baja, alta, urgente alta, sin datos recientes y un ciclo que los recorre). La pantalla muestra «DEMO · datos simulados» todo el tiempo.

GlucoVista consulta como máximo una vez por minuto.

---

## TV Android

### Instalar

1. En el TV: **Ajustes → Preferencias del dispositivo → Información** y pulsa 7 veces «Compilación» para activar las opciones de desarrollador; luego activa **Depuración por USB / ADB por red**.
2. Desde un computador con [ADB](https://developer.android.com/tools/adb) en la misma red:
   ```bash
   adb connect IP_DEL_TV
   adb install -r GlucoVista-2.2.0.apk
   ```
   (También sirve copiar la APK a un pendrive e instalarla con un explorador de archivos.)
3. GlucoVista aparece en el inicio del TV. Al abrirla por primera vez, acepta el aviso, elige la fuente y conecta la cuenta: la conexión se prueba antes de guardar.

### Control remoto

- **Flechas** para moverse (el elemento con foco tiene un borde celeste), **OK** para elegir.
- En la pantalla principal, **OK** o **Menú** abre el menú.
- **Atrás** cierra el diálogo abierto; en la pantalla principal pasa a la miniatura (ver abajo).

### Seguir viendo la glucosa con otra app (miniatura)

Al pulsar **Inicio**, abrir otra app, pulsar **Atrás** en la pantalla principal o elegir **Modo miniatura** en el menú, GlucoVista sigue a la vista. Qué modo usa depende del equipo:

| Equipo | Miniatura |
|---|---|
| TV con **Android 14 o superior** y función Picture-in-Picture | PiP del sistema (16:9) |
| TV con **Android 13 o anterior** (aunque declare PiP), o TV 14+ sin la función | Ventana flotante propia |
| Teléfono/tablet **Android 8+** con la función PiP | PiP del sistema |
| Teléfono/tablet **Android 5, 6 o 7**, o sin la función | Ventana flotante propia |

1. **Picture-in-Picture (PiP)**: ventana 16:9 con solo el valor, la flecha y la antigüedad.
   Para saber si tu equipo declara PiP:
   ```bash
   adb shell pm list features | grep picture
   ```
   Si aparece `feature:android.software.picture_in_picture`, lo tiene. En TV solo se usa desde Android 14; antes suele faltar o funcionar mal (por ejemplo en TCL con Android TV 11).
2. **Ventana flotante propia**: una tarjeta pequeña (estilo Material 3, con el color del rango) en la esquina superior, que no recibe toques ni foco y se actualiza cada minuto. Necesita el permiso **«Mostrar sobre otras apps»**; en Android 5.x se concede al instalar y no hace falta nada más. En los demás, GlucoVista intenta abrir ese ajuste; como muchos TV no lo tienen, se puede dar por ADB:
   ```bash
   adb shell appops set com.glucovista.app SYSTEM_ALERT_WINDOW allow
   ```
   Mientras la ventana flotante está activa, la pantalla principal deja de consultar (para no duplicar). Al volver a la app, la ventana desaparece.
3. **Menú → Salir de GlucoVista** cierra todo: la app, la ventana flotante y la miniatura.

El menú indica qué modo tiene tu equipo (PiP, ventana flotante o «falta el permiso»).

La pantalla se mantiene encendida mientras GlucoVista está visible. En **Ajustes** también hay:

- **Brillo nocturno**: atenuar la pantalla siempre o por horario.
- **Protección contra pantalla quemada** (activada por defecto): mueve todo el contenido unos píxeles cada 3 minutos, para que una pantalla encendida día y noche no se marque.
- **Abrir GlucoVista al encender el equipo** (apagada por defecto): útil para un TV o teléfono dedicado. En Android 10 o superior el sistema solo lo permite si la app tiene el permiso «Mostrar sobre otras apps» (el mismo de la ventana flotante); el ajuste lo explica.

---

## Teléfono o tablet Android

1. Copia `GlucoVista-2.2.0.apk` al teléfono, ábrela y permite «instalar apps desconocidas» para el explorador que uses.
2. La interfaz se adapta a vertical y horizontal (en vertical, los menús aparecen como hojas inferiores). Con **Inicio** pasa a Picture-in-Picture (Android 8 o superior) o a la ventana flotante (Android 5–7).

### Notificación con la glucosa

En el menú: **Notificación con la glucosa** (no aparece en TV). Muestra una notificación fija y silenciosa con el valor, la flecha y el rango; la antigüedad en el texto; y el **número dibujado en el ícono de la barra de estado** (Android 6+). Se ve en la pantalla de bloqueo, tocarla abre la app y el botón **Ocultar** la apaga. En Android 13+ se pide el permiso de notificaciones al activarla. Si estaba encendida, vuelve sola tras reiniciar el teléfono o actualizar la app.

**Consumo de batería**: solo consulta con la **pantalla encendida** (una vez por minuto) y al instante al encender o desbloquear. Con la pantalla apagada **no hace consultas**, no usa alarmas ni mantiene el teléfono despierto. Cada consulta pesa unos pocos kilobytes.

---

## ESP32 «Cheap Yellow Display»

Una pantalla de velador autónoma, sin teléfono ni TV.

### Comprar

Busca **ESP32-2432S028R** («Cheap Yellow Display», pantalla táctil de 2,8″, 320×240). Hay dos versiones:

| Placa | Pantalla | Archivo |
|---|---|---|
| Un puerto micro-USB (la más común) | ILI9341 | `esp32/bin/glucovista-cyd.bin` |
| Dos puertos (micro-USB + USB-C) | ST7789 | `esp32/bin/glucovista-cyd2usb.bin` |

Si no sabes cuál tienes, prueba primero `glucovista-cyd.bin`; si la imagen sale mal, graba la otra.

### Grabar (desde el navegador)

1. Abre **https://espressif.github.io/esptool-js/** en **Chrome o Edge** de un computador.
2. Conecta la placa por USB, pulsa **Connect** y elige el puerto (si no aparece, instala el controlador USB-serie CH340/CP210x).
3. En **Flash Address** escribe `0x0`, elige el archivo `.bin` y pulsa **Program**.
4. Al terminar, pulsa el botón **RST** de la placa.

### Configurar

1. La primera vez la placa crea la red WiFi **`GlucoVista-XXXX`** (clave `glucovista`). Conéctate con el celular y abre **http://192.168.4.1**.
2. Elige tu WiFi (solo 2,4 GHz), la fuente (LibreLinkUp o Nightscout) con sus datos, el nombre, la zona horaria y los rangos. **Guardar y reiniciar**.
3. Uso: **toque corto** en la pantalla (o botón BOOT) = modo noche; **mantener 4 segundos** = volver a la configuración.
4. Si los colores se ven en negativo o el rojo sale azul, en la configuración hay opciones para invertir colores e intercambiar rojo/azul; también se puede girar la pantalla 180°.

Más detalles técnicos en [`esp32/README.md`](esp32/README.md).

---

## iPhone (próximamente)

La versión para navegador e iPhone (app web «Agregar a pantalla de inicio») está en preparación: necesita un servidor intermediario, porque el navegador no puede consultar LibreLinkUp directamente, y su tecnología todavía se está definiendo. La interfaz ya está lista para eso: todo el acceso a datos pasa por un único módulo (`web/datos.js`) con un espacio reservado para la implementación HTTP, con el mismo formato de datos que usa la app Android. Por ahora, si abres `web/index.html` en un navegador verás el aviso «Versión web: próximamente».

## Apple TV

**No soportado.** Requiere una app nativa compilada en un Mac con las herramientas de Apple, fuera del alcance de este proyecto.

---

## Privacidad

- Sin publicidad, analítica ni telemetría.
- Las credenciales se guardan solo en el equipo (preferencias privadas de la app / memoria de la placa). La interfaz nunca recibe la contraseña de vuelta (se muestra enmascarada) y guardar los ajustes sin escribirla no la borra.

## Compilar desde el código

| Qué | Comando | Notas |
|---|---|---|
| APK | `android/build.sh` | javac → dex → smali → apktool → firma debug de uber-apk-signer (sin Gradle) |
| Verificar la APK | `android/verify.sh` | manifiesto, permisos, PiP/TV, assets idénticos a `web/`, anotaciones del puente y compatibilidad con Chromium 37 (acorn ES5, revisión de APIs y doiuse; instala esas herramientas con npm la primera vez) |
| Temas de color | `node web/tools/generar_temas.js` | genera `web/temas.css` (clases estáticas por estilo, modo, contraste, paleta y rango) con `web/logica.js`, la misma lógica que usa la interfaz |
| Pruebas de temas | `node tests/temas/probar.js` | contraste de todas las combinaciones (AA; AAA con alto contraste), código de tema, unidades y modo automático |
| Pruebas del cliente de datos | `android/tests/run.sh` | Java en el host contra respuestas JSON de ejemplo |
| Pruebas de la interfaz | `python3 tests/ui/capturas.py` | Chrome headless + Playwright con un puente simulado; guarda capturas |
| Firmware ESP32 | `esp32/build.sh` | arduino-cli + núcleo ESP32 2.0.17; genera los dos `.bin` |
| Pruebas del firmware | `esp32/tests/extraer_y_probar.sh` | fechas y flechas con g++ en el host |

La interfaz es **una sola**: `web/` es la fuente y `android/build.sh` la copia a `android/assets/`. Todo el acceso a datos pasa por `web/datos.js`.

## Estructura

```
README.md
android/   código Java propio (sin androidx ni frameworks), manifiesto, recursos, assets, build.sh, verify.sh, tests/
web/       interfaz compartida (index.html, app.css, temas.css, logica.js, app.js, datos.js), tools/ + manifest e íconos
esp32/     firmware completo, platformio.ini, README, build.sh, tests/ y bin/
tests/ui/  pruebas visuales de la interfaz
tests/compat/ revisión de compatibilidad del JS con Chromium 37
tests/temas/  pruebas de contraste, código de tema, unidades y modo automático
builds/    GlucoVista-2.2.0.apk
```

---

**Recuerda:** GlucoVista es una herramienta secundaria de visualización, solo informativa. **No es un dispositivo médico**; no tomes decisiones de tratamiento ni de dosis con ella.
