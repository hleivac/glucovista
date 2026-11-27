# Instalar en Android (TV, teléfono y tablet)

## TV Android

### Instalar

1. En el TV: **Ajustes → Preferencias del dispositivo → Información** y pulsa 7 veces «Compilación» para activar las opciones de desarrollador; luego activa **Depuración por USB / ADB por red**.
2. Desde un computador con [ADB](https://developer.android.com/tools/adb) en la misma red:
   ```bash
   adb connect IP_DEL_TV
   adb install -r GlucoVista-2.5.0.apk
   ```
   (También sirve copiar la APK a un pendrive e instalarla con un explorador de archivos.)
3. GlucoVista aparece en el inicio del TV. Al abrirla por primera vez, acepta el aviso, elige la fuente y conecta la cuenta: la conexión se prueba antes de guardar.

### Actualizar desde la 2.2.0 o anterior (una sola vez)

Desde la 2.3.0 la APK se firma con una **llave privada nueva** (antes se usaba una llave de pruebas pública, con la que cualquiera podía firmar una «actualización» falsa). Android no permite actualizar sobre una firma distinta, así que **hay que desinstalar una vez** y volver a instalar; se pierde la configuración y hay que conectar la cuenta de nuevo:

```bash
adb uninstall com.glucovista.app
adb install GlucoVista-2.5.0.apk
adb shell appops set com.glucovista.app SYSTEM_ALERT_WINDOW allow   # volver a dar el permiso de ventana flotante
```

En adelante las actualizaciones se instalan encima, como siempre. Para comprobar que una APK es auténtica, su certificado debe tener esta huella **SHA-256**:

```
96:61:01:7C:53:63:EA:B4:B7:AC:92:FE:BD:F9:E1:6F:FA:5C:E7:09:F2:A3:F3:BA:7D:AE:7A:52:1F:1B:FA:10
```

(por ejemplo con `apksigner verify --print-certs GlucoVista-2.5.0.apk`). Si la huella no coincide, no la instales.

Desde la 2.3.0 en adelante (por ejemplo, de la 2.3.0 a la 2.3.1) las actualizaciones se instalan encima con `adb install -r` y se conservan la configuración y el permiso de la ventana flotante.

### Actualizaciones desde la app

Desde la 2.4.0 GlucoVista puede buscar versiones nuevas publicadas en GitHub:

- **Ajustes → Actualizaciones**: **Automático** (por defecto: como máximo una vez al día, al abrir o volver a la app) o **Solo manual**, y el botón **Buscar actualizaciones** (también en el menú → Actualizaciones).
- Si hay una versión nueva aparece un aviso discreto en la pantalla principal («Versión X disponible»; en TV se llega con las flechas y se abre con OK) y en el menú. Nunca tapa una alerta de glucosa.
- **Descargar e instalar** muestra el progreso (se puede cancelar), verifica el archivo (suma SHA-256, paquete, versión y firma idéntica a la instalada) y abre el instalador de Android.
- La primera vez Android pide permitir a GlucoVista **«Instalar apps desconocidas»**; la app abre ese ajuste. En los TV que no lo tienen, instala la APK como siempre: `adb install -r GlucoVista-X.Y.Z.apk` o con un pendrive.
- Mientras el proyecto no esté publicado, la búsqueda automática no muestra nada y la manual dice «Las actualizaciones desde la app estarán disponibles cuando el proyecto se publique».

Qué se envía a GitHub: ver [Privacidad y seguridad](seguridad.md).

### Control remoto

- **Flechas** para moverse (el elemento con foco tiene un borde celeste), **OK** para elegir.
- En la pantalla principal, **OK** o **Menú** abre el menú.
- **Atrás** cierra el diálogo abierto; en la pantalla principal pasa a la miniatura (ver abajo) si está activada **Miniatura automática al salir** (lo está por defecto en TV).

### Seguir viendo la glucosa con otra app (miniatura)

Hay tres cosas distintas:

| Opción | Dónde | Qué hace | Por defecto |
|---|---|---|---|
| **Miniatura automática al salir** | Ajustes → Pantalla | Al pulsar **Inicio**, abrir otra app o pulsar **Atrás** en la pantalla principal, GlucoVista pasa sola a la miniatura. Desactivada, Inicio y Atrás funcionan como en cualquier app (Atrás la manda al fondo o la cierra, según el sistema) | Activada en **TV**; desactivada en **teléfonos y tablets** |
| **Modo miniatura ahora** | Menú | Pasa a la miniatura en ese momento, esté o no activado el ajuste anterior | — |
| **Notificación con la glucosa** | Menú (solo teléfonos y tablets) | Notificación fija con el valor en la barra y en la pantalla de bloqueo, sin abrir la app ([ver abajo](#notificación-con-la-glucosa)) | Se activa al terminar el primer uso en teléfonos y tablets |

Qué miniatura usa depende del equipo:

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
2. **Ventana flotante propia**: una tarjeta compacta y translúcida (número y flecha a la izquierda; rango y antigüedad a la derecha; borde y barra de acento del color del rango) en la esquina que elijas, que no recibe toques ni foco y se actualiza cada minuto. Su tamaño (pequeño, mediano o grande), la opacidad del fondo y la esquina se cambian en **Apariencia → Ventana flotante** ([detalles](personalizacion.md#ventana-flotante-apariencia--ventana-flotante)). Necesita el permiso **«Mostrar sobre otras apps»**; en Android 5.x se concede al instalar y no hace falta nada más. En los demás, GlucoVista intenta abrir ese ajuste; como muchos TV no lo tienen, se puede dar por ADB:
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


## Teléfono o tablet Android

1. Copia `GlucoVista-2.5.0.apk` al teléfono, ábrela y permite «instalar apps desconocidas» para el explorador que uses.
2. La interfaz se adapta a vertical y horizontal (en vertical, los menús aparecen como hojas inferiores).
3. En el teléfono lo recomendado es la **notificación con la glucosa**, que se activa sola al terminar el primer uso. Inicio y Atrás funcionan como en cualquier app. Si prefieres que al salir pase sola a Picture-in-Picture (Android 8 o superior) o a la ventana flotante (Android 5–7), activa **Ajustes → Miniatura automática al salir**; **Menú → Modo miniatura ahora** funciona siempre.
   - Desde la 2.5.0, en los teléfonos que la tenían activada desde antes de la 2.3.2 y usan la notificación, la miniatura automática se apaga una sola vez al actualizar, con un aviso.
   - Si cierras la miniatura con la cruz, la próxima vez que abras la app te pregunta si quieres que deje de abrirse sola. Pregunta una sola vez.

### Notificación con la glucosa

En el menú: **Notificación con la glucosa** (no aparece en TV). Muestra una notificación fija y silenciosa con el valor, la flecha y el rango; la antigüedad en el texto y la **hora de la lectura** (la dibuja el sistema); y el **número dibujado en el ícono de la barra de estado** (Android 6+). En la pantalla de bloqueo se ve el valor **sin el nombre del paciente**. Tocarla abre la app y el botón **Ocultar** la apaga. Si estaba encendida, vuelve sola tras reiniciar el teléfono o actualizar la app.

- **Por defecto**: en teléfonos y tablets se activa al terminar el primer uso (después de aceptar el aviso y conectar la cuenta o elegir DEMO). En **Android 13 o superior** GlucoVista explica para qué es y luego Android pide el permiso de notificaciones. Si lo rechazas, queda desactivada y no se vuelve a preguntar; para activarla después, toca **Menú → Notificación con la glucosa**: abre los ajustes de notificaciones del sistema para que la permitas.
- **Al actualizar desde la 2.3.1 o anterior** no cambia nada: la notificación y la miniatura automática quedan como las tenías.

La notificación se recalcula cada minuto y en el segundo exacto en que la lectura deja de estar vigente: pasa a **«Sin datos recientes»** a tiempo aunque una consulta quede colgada (cada consulta tiene además un plazo total de 25 s).

**Consumo de batería**: solo consulta con la **pantalla encendida** (una vez por minuto) y al instante al encender o desbloquear. Con la pantalla apagada **no hace consultas** ni mantiene el teléfono despierto, salvo que actives **Alertas con la pantalla apagada** (ver [Alertas](alertas.md)). Cada consulta pesa unos pocos kilobytes.

---
[← Volver al README](../README.md) · [Índice de la documentación](README.md)

