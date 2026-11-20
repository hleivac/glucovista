# GlucoVista 2.3.0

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
| TV con Android TV / Google TV | ✅ | APK `builds/GlucoVista-2.3.0.apk` |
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

## Alertas sonoras (Menú → Alertas)

> Las alertas de GlucoVista son un **complemento**: no reemplazan las alarmas del sensor, del lector ni de la app oficial. Mantén siempre activadas esas alarmas.

- **Tipos** (cada uno se activa por separado): **urgente baja** (activada por defecto), baja, alta, urgente alta, **sin datos** (tras 10 a 60 min sin una lectura vigente) y **caída rápida** (flecha hacia abajo o doble).
- **Sonidos** generados por la propia app (insistente, suave, campana, descendente, aviso corto) o **un sonido del sistema** elegido con el selector de Android. Botón **Probar** y **volumen** propio. Suenan por el canal de **alarma**, así que no dependen del volumen multimedia.
- **Repetición** mientras la alerta siga activa (cada 5 min a cada 2 h). Para no sonar de más, hay un margen de 5 mg/dL antes de dar por terminada una alerta, y un solo sonido cubre todas las alertas que tocaban a la vez.
- **Silenciar**: botón grande **«Silenciar 30 min»** (con foco, se pulsa con OK en el control remoto) y también 15 o 60 min; en el teléfono, la notificación de la alerta tiene la acción **«Silenciar 30 min»**.
- **Horario de silencio** (por ejemplo 23:00–07:00): calla todas las alertas **salvo la urgente baja, que nunca se silencia por horario**.
- La pantalla muestra la alerta activa con los colores del rango, respetando el estilo, el alto contraste y las unidades.
- Las alertas se deciden en el código nativo después de cada lectura (pantalla, ventana flotante y notificación). **Una lectura inválida, vieja o con fecha futura nunca dispara alertas de rango**; solo cuenta para la alerta «sin datos».
- **Alertas con la pantalla apagada** (teléfonos, apagado por defecto): con la «Notificación con la glucosa» activa, consulta cada unos 5 minutos aunque la pantalla esté apagada, con una alarma del sistema y un bloqueo parcial de reposo de 40 s como máximo por consulta. **Gasta más batería**, y Android puede retrasar las consultas cuando el teléfono lleva rato en reposo.

## Fuentes de datos

- **LibreLinkUp**: usa una **cuenta de seguidor** (la que recibe la invitación del paciente desde la app LibreLink), **no** la cuenta principal del paciente. Si LibreLinkUp pide aceptar términos nuevos, abre una vez la app oficial LibreLinkUp con esa cuenta y acéptalos. La región puede quedar en «Automática / Global».
- **Nightscout**: la dirección de tu sitio (con o sin `https://`, con o sin `/` final) y, si lo usas, un token de solo lectura. Por seguridad, el token **solo se envía por `https://`** o por `http://` dentro de la red local (192.168.x.x, 10.x.x.x, 172.16–31.x.x o nombres `.local`); la app avisa si escribes `http://`.
- Si cambias el correo o la región de LibreLinkUp, o la dirección de Nightscout, **hay que escribir la contraseña o el token de nuevo**: un secreto guardado nunca se envía a un destino distinto. Al cambiar de fuente se borran la contraseña, el token y la sesión de la fuente anterior.
- **Ajustes → Olvidar cuenta** borra del equipo el correo, la contraseña, el token, la sesión y el nombre del paciente (conserva la apariencia y las alertas) y vuelve al asistente.
- **DEMO**: datos simulados, sin cuenta, con escenarios (en rango, baja, urgente baja, alta, urgente alta, sin datos recientes y un ciclo que los recorre). La pantalla muestra «DEMO · datos simulados» todo el tiempo.

GlucoVista consulta como máximo una vez por minuto.

---

## TV Android

### Instalar

1. En el TV: **Ajustes → Preferencias del dispositivo → Información** y pulsa 7 veces «Compilación» para activar las opciones de desarrollador; luego activa **Depuración por USB / ADB por red**.
2. Desde un computador con [ADB](https://developer.android.com/tools/adb) en la misma red:
   ```bash
   adb connect IP_DEL_TV
   adb install -r GlucoVista-2.3.0.apk
   ```
   (También sirve copiar la APK a un pendrive e instalarla con un explorador de archivos.)
3. GlucoVista aparece en el inicio del TV. Al abrirla por primera vez, acepta el aviso, elige la fuente y conecta la cuenta: la conexión se prueba antes de guardar.

### Actualizar desde la 2.2.0 o anterior (una sola vez)

Desde la 2.3.0 la APK se firma con una **llave privada nueva** (antes se usaba una llave de pruebas pública, con la que cualquiera podía firmar una «actualización» falsa). Android no permite actualizar sobre una firma distinta, así que **hay que desinstalar una vez** y volver a instalar; se pierde la configuración y hay que conectar la cuenta de nuevo:

```bash
adb uninstall com.glucovista.app
adb install GlucoVista-2.3.0.apk
adb shell appops set com.glucovista.app SYSTEM_ALERT_WINDOW allow   # volver a dar el permiso de ventana flotante
```

En adelante las actualizaciones se instalan encima, como siempre. Para comprobar que una APK es auténtica, su certificado debe tener esta huella **SHA-256**:

```
96:61:01:7C:53:63:EA:B4:B7:AC:92:FE:BD:F9:E1:6F:FA:5C:E7:09:F2:A3:F3:BA:7D:AE:7A:52:1F:1B:FA:10
```

(por ejemplo con `apksigner verify --print-certs GlucoVista-2.3.0.apk`). Si la huella no coincide, no la instales.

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

1. Copia `GlucoVista-2.3.0.apk` al teléfono, ábrela y permite «instalar apps desconocidas» para el explorador que uses.
2. La interfaz se adapta a vertical y horizontal (en vertical, los menús aparecen como hojas inferiores). Con **Inicio** pasa a Picture-in-Picture (Android 8 o superior) o a la ventana flotante (Android 5–7).

### Notificación con la glucosa

En el menú: **Notificación con la glucosa** (no aparece en TV). Muestra una notificación fija y silenciosa con el valor, la flecha y el rango; la antigüedad en el texto y la **hora de la lectura** (la dibuja el sistema); y el **número dibujado en el ícono de la barra de estado** (Android 6+). En la pantalla de bloqueo se ve el valor **sin el nombre del paciente**. Tocarla abre la app y el botón **Ocultar** la apaga. En Android 13+ se pide el permiso de notificaciones al activarla. Si estaba encendida, vuelve sola tras reiniciar el teléfono o actualizar la app.

La notificación se recalcula cada minuto y en el segundo exacto en que la lectura deja de estar vigente: pasa a **«Sin datos recientes»** a tiempo aunque una consulta quede colgada (cada consulta tiene además un plazo total de 25 s).

**Consumo de batería**: solo consulta con la **pantalla encendida** (una vez por minuto) y al instante al encender o desbloquear. Con la pantalla apagada **no hace consultas** ni mantiene el teléfono despierto, salvo que actives **Alertas con la pantalla apagada** (ver [Alertas sonoras](#alertas-sonoras-menú--alertas)). Cada consulta pesa unos pocos kilobytes.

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

1. La primera vez la placa crea la red WiFi **`GlucoVista-XXXX`** con una **clave propia de cada placa**, que se genera al primer arranque y **aparece en la pantalla** (ya no hay una clave fija). Conéctate con el celular y abre **http://192.168.4.1**.
2. Elige tu WiFi (solo 2,4 GHz), la fuente (LibreLinkUp o Nightscout) con sus datos, el nombre, la zona horaria y los rangos. **Guardar y reiniciar**. El portal revisa todo antes de guardar (rangos en orden, región y zona de una lista, dirección de Nightscout válida) y, si cambias el correo, la región o la dirección, pide la clave o el token de nuevo.
3. Uso: **toque corto** en la pantalla (o botón BOOT) = modo noche; **mantener 4 segundos** = volver a la configuración.
4. Si los colores se ven en negativo o el rojo sale azul, en la configuración hay opciones para invertir colores e intercambiar rojo/azul; también se puede girar la pantalla 180°.
5. **Pitidos** (opcional, apagado por defecto): con un parlante pequeño en el conector **SPEAK** (GPIO 26), tres pitidos en cada consulta con **urgente baja vigente** y un pitido largo cada 5 min **sin datos recientes**. Son un complemento: no reemplazan las alarmas oficiales.
6. **Borrar todo** (al final del portal): borra la red WiFi, las cuentas, las claves y los ajustes, y genera una clave de portal nueva. Úsalo antes de regalar o desechar la placa: la memoria de la placa **no está cifrada** y alguien con el equipo en la mano podría leer la clave WiFi y la de LibreLinkUp.

La pantalla se redibuja aparte de la red: aunque una consulta quede colgada, el valor pasa a «Sin datos recientes» a tiempo. Una lectura con fecha futura se considera vieja.

Más detalles técnicos en [`esp32/README.md`](esp32/README.md).

---

## iPhone (próximamente)

La versión para navegador e iPhone (app web «Agregar a pantalla de inicio») está en preparación: necesita un servidor intermediario, porque el navegador no puede consultar LibreLinkUp directamente, y su tecnología todavía se está definiendo. La interfaz ya está lista para eso: todo el acceso a datos pasa por un único módulo (`web/datos.js`) con un espacio reservado para la implementación HTTP, con el mismo formato de datos que usa la app Android. Por ahora, si abres `web/index.html` en un navegador verás el aviso «Versión web: próximamente».

## Apple TV

**No soportado.** Requiere una app nativa compilada en un Mac con las herramientas de Apple, fuera del alcance de este proyecto.

---

## Privacidad y seguridad

- Sin publicidad, analítica ni telemetría. La app solo se conecta al servidor de datos que configures.
- **Credenciales cifradas** con el almacén de claves del equipo (Android Keystore): la contraseña de LibreLinkUp, el token de Nightscout y el token de sesión se guardan cifrados con **AES-256-GCM** (Android 6 o superior) o con una llave **RSA-2048** que envuelve una clave AES (Android 5.x). Las versiones anteriores se migran solas al primer arranque. Si el almacén se reinicia (por ejemplo al cambiar el bloqueo de pantalla en algunos equipos), la app lo explica y pide escribir la contraseña de nuevo; nunca deja secretos en texto plano.
- **Sin respaldos ni transferencias**: `allowBackup="false"` y reglas de exclusión para Android 6–11 y 12+; las preferencias no viajan a la nube ni a un equipo nuevo.
- La interfaz nunca recibe la contraseña de vuelta (se muestra «(sin cambios)»). Un secreto guardado no se envía a un destino distinto (correo, región o dirección nuevos) y al cambiar de fuente o con **Olvidar cuenta** se borran. La sesión de LibreLinkUp se asocia a la cuenta con un HMAC con sal aleatoria del equipo.
- Nada de secretos en registros (`verify.sh` comprueba que no hay llamadas a `android.util.Log`).
- HTTPS validado con las autoridades del **sistema** (nunca las instaladas por el usuario); en Android 5–7.0 se suman solo las raíces ISRG. El token no viaja por `http://` fuera de la red local.
- Respuestas hostiles acotadas: JSON con profundidad máxima, cuerpo máximo de 512 KB, plazo total de 25 s por consulta, valores imposibles (NaN, 0, > 700) o fechas futuras descartados.
- La interfaz tiene una política de seguridad de contenido (CSP) que impide ejecutar código que no venga de la propia app, y la actividad usa `taskAffinity=""` (contra el secuestro de tareas en Android < 11).
- APK firmada con la llave privada del dueño (huella publicada arriba en [Actualizar desde la 2.2.0](#actualizar-desde-la-220-o-anterior-una-sola-vez)).
- ESP32: portal con clave propia de cada placa, secretos que no se muestran, validación de todo lo que se guarda y «Borrar todo». La memoria de la placa no va cifrada (ver arriba).

## Compilar desde el código

| Qué | Comando | Notas |
|---|---|---|
| APK | `GV_SIGNING_ENV=/ruta/privada/signing.env android/build.sh` | javac → dex → smali → apktool → firma con la llave privada (sin Gradle). La llave **no** está en el repositorio: se indica con `GV_KS`, `GV_KS_ALIAS` y `GV_KS_PASS` o con un archivo `signing.env` fuera del repo; sin ella el script se detiene (nunca firma con una llave debug) |
| Verificar la APK | `android/verify.sh` | firma (huella del dueño, no la llave debug), manifiesto, permisos, PiP/TV, respaldos excluidos, receptores no exportados, sin `Log`, WAKE_LOCK solo si se usa, CSP, assets idénticos a `web/`, anotaciones del puente y compatibilidad con Chromium 37 (acorn ES5, revisión de APIs y doiuse; instala esas herramientas con npm la primera vez) |
| Temas de color | `node web/tools/generar_temas.js` | genera `web/temas.css` (clases estáticas por estilo, modo, contraste, paleta y rango) con `web/logica.js`, la misma lógica que usa la interfaz |
| Pruebas de temas | `node tests/temas/probar.js` | contraste de todas las combinaciones (AA; AAA con alto contraste), código de tema, unidades y modo automático |
| Pruebas del cliente de datos | `android/tests/run.sh` | Java en el host contra respuestas JSON de ejemplo: lecturas, cifrado de credenciales, alertas y regresión de la revisión de seguridad (`reg*`) |
| Pruebas de la interfaz | `python3 tests/ui/capturas.py` | Chrome headless + Playwright con un puente simulado; guarda capturas (incluye lectura inválida, intento de XSS con la CSP activa, aviso de `http://` y «Olvidar cuenta») |
| Firmware ESP32 | `esp32/build.sh` | arduino-cli + núcleo ESP32 2.0.17; genera los dos `.bin` |
| Pruebas del firmware | `esp32/tests/extraer_y_probar.sh` | funciones puras del firmware con g++ en el host: fechas, antigüedad, validaciones del portal, red local, Nightscout y flechas |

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
builds/    GlucoVista-2.3.0.apk
```

## Licencia

Copyright © 2026 hleivac.

GlucoVista es software libre: puedes redistribuirlo y modificarlo bajo los términos de la **GNU General Public License**, publicada por la Free Software Foundation, versión 3 o (a tu elección) cualquier versión posterior (`GPL-3.0-or-later`). Se distribuye con la esperanza de que sea útil, pero **sin ninguna garantía**, ni siquiera la garantía implícita de comerciabilidad o idoneidad para un fin determinado. El texto completo está en [`LICENSE`](LICENSE).

Los componentes de terceros (certificados raíz y librerías del firmware ESP32) conservan sus licencias, todas compatibles: ver [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).

¿Quieres contribuir? Las contribuciones se aceptan bajo la misma licencia. Para mantener abierta la posibilidad de ofrecer una licencia comercial aparte en el futuro, antes de incluir cambios de terceros se les pedirá aceptar un acuerdo de contribución (CLA).

---

**Recuerda:** GlucoVista es una herramienta secundaria de visualización, solo informativa. **No es un dispositivo médico**; no tomes decisiones de tratamiento ni de dosis con ella.
