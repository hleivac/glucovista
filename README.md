<p align="center"><img src="web/icon.svg" width="96" alt="GlucoVista"></p>

<h1 align="center">GlucoVista</h1>

<p align="center">Convierte un TV Android, un teléfono viejo o una placa ESP32 en una pantalla de glucosa para la casa.<br>Sin comprar monitores caros.</p>

<p align="center">
  <img src="manual/img/tv.png" width="620" alt="GlucoVista en un TV con el estilo Brisa noche: 112 mg/dL estable, en rango, gráfico de las últimas 3 horas, bomba y día del sensor">
  <img src="manual/img/telefono.png" width="170" alt="GlucoVista en un teléfono con el estilo Brisa noche">
</p>

Muestra en grande la última lectura del sensor continuo de un familiar (FreeStyle Libre vía **LibreLinkUp**, o **Nightscout**), para verla desde el otro lado de la pieza. Gratis, sin publicidad ni analítica.

> ⚠️ **No es un dispositivo médico.** Es una herramienta secundaria, solo informativa: no tomes decisiones de tratamiento ni de dosis con ella y mantén activas las alarmas oficiales del sensor.
>
> **Proyecto no oficial.** No está afiliado a Abbott ni a Nightscout, ni cuenta con su respaldo. FreeStyle Libre y LibreLinkUp son marcas de sus respectivos dueños. LibreLinkUp se consulta sin una API oficial: puede dejar de funcionar en cualquier momento; revisa sus términos de uso.
>
> 🧪 **Beta.** Las alertas nocturnas todavía no se han probado en condiciones reales. En TV no hay alertas con la pantalla apagada; en teléfonos vienen desactivadas y Android puede retrasarlas ([detalles](manual/alertas.md)). ¿Algo falla? [Infórmalo](https://github.com/hleivac/glucovista/issues/new/choose) sin incluir claves ni datos de salud.

## Así se ve en un TV

Mientras usas el TV, la ventana flotante deja a la vista la glucosa, la flecha de tendencia, el rango y la antigüedad de la lectura.

<p align="center">
  <img src="manual/img/tv-ventana-flotante-1.png" width="410" alt="Ventana flotante de GlucoVista arriba al centro del inicio de un TV: 162, estable, en rango, hace 1 minuto">
  <img src="manual/img/tv-ventana-flotante-2.png" width="410" alt="Ventana flotante de GlucoVista sobre un fondo oscuro en el inicio de un TV: 142, estable, en rango, hace 1 minuto">
</p>

<p align="center">
  <img src="manual/img/tv-ventana-flotante-1-detalle.png" width="410" alt="Detalle de la ventana flotante: 162, estable, en rango, hace 1 minuto">
  <img src="manual/img/tv-ventana-flotante-2-detalle.png" width="410" alt="Detalle de la ventana flotante: 142, estable, en rango, hace 1 minuto">
</p>

<p align="center"><sub>Las demás apps, marcas y fondos pertenecen a sus dueños y no tienen relación con GlucoVista. El inicio del TV no es parte de la app.</sub></p>

## Vistas

Además de la pantalla principal, GlucoVista muestra el resumen del día, cómo fue la noche, cuándo toca cambiar el sensor y la bomba, a toda la familia en una pantalla y un modo velador para el dormitorio.

<p align="center">
  <img src="manual/img/vista-dia.png" width="160" alt="Resumen del día: 80 % del tiempo en rango, promedio, mínimo y máximo, y el día por horas">
  <img src="manual/img/vista-noche.png" width="160" alt="Cómo fue la noche: frase de resumen, % en rango, la más baja, el gráfico de la noche y lo que pasó">
  <img src="manual/img/vista-sensor.png" width="160" alt="Sensor y bomba: día 4 de 14 del sensor, reservorio y batería de la bomba">
  <img src="manual/img/vista-familia.png" width="160" alt="Familia: una tarjeta por persona, con el dato viejo tachado">
  <img src="manual/img/vista-velador.png" width="160" alt="Modo velador: fondo negro y el número en un tono cálido y tenue">
</p>

### Moverse sin pasar por el menú

- **📱 En el teléfono:** desliza **a la derecha** para ver cómo fue la noche, **a la izquierda** para el resumen del día y **hacia arriba** para la familia; el gesto contrario vuelve a la pantalla principal. **Hacia abajo** pide una lectura nueva. La **lámpara** junto al menú abre el modo velador y **tocar los días del sensor** abre «Sensor y bomba».
- **🙂 Imagen de perfil:** cada persona puede tener un dibujo (20 para elegir, para todas las edades) o sus iniciales, antes del nombre y en Familia. Se elige en **Menú → Imagen de perfil** o tocando la imagen, y se guarda solo en ese equipo.
- **📺 En el TV:** abajo quedan las pestañas en reposo, tenues. Con el control, **▼** las abre, **◀ ▶** eligen, **OK** abre la vista y **▲** o **Atrás** las ocultan.

<p align="center">
  <img src="manual/img/tv-pestanas.png" width="620" alt="TV con la barra de pestañas abierta: Ahora, Resumen, Noche (elegida), Sensor, Familia, Velador y Menú">
</p>

## Características

- **Lectura a distancia:** número enorme, flecha de tendencia, antigüedad y color por rango.
- **Nunca muestra un dato viejo como actual:** pasa a «Sin datos recientes», tachado y en gris.
- **Sigue a la vista con otras apps:** Picture-in-Picture o ventana flotante en TVs sin PiP.
- **Alertas con sonido** para urgente baja, baja, alta, urgente alta, sin datos y caída rápida.
- **Resúmenes y más vistas:** resumen del día, cómo fue la noche, sensor y bomba (cuándo toca cambiarlos), familia (varias personas en una pantalla) y modo velador para el dormitorio, a un gesto en el teléfono o con las pestañas del control remoto en el TV.
- **Widgets** de pantalla de inicio en el teléfono, con el número, la flecha y las últimas 3 horas.
- **Personalizable:** siete estilos (Material You, iPhone, Aurora, Instrumento, Capas, Curva y Brisa), claro u oscuro, alto contraste, paleta para daltonismo, mg/dL o mmol/L.
- **Hecha para equipos viejos:** Android 5.0 o superior, aunque el WebView nunca se haya actualizado; APK de ~250 KB.
- **Segura:** credenciales cifradas con el almacén de claves de Android y [medidas de seguridad documentadas](manual/seguridad.md).

## Plataformas

| Equipo | Estado |
|---|---|
| TV Android / Google TV | ✅ |
| Teléfono o tablet Android 5.0+ | ✅ |
| ESP32 «Cheap Yellow Display» | ✅ |
| iPhone | 🧪 En preparación ([detalles](manual/iphone.md)) |
| Navegador | 🕓 Próximamente |
| Apple TV | ❌ No soportado |

## Instalación fácil

### 📺 En un TV con Android TV o Google TV

1. En el TV, abre Play Store e instala **Downloader**.
2. Ábrela y escribe el código **`8242085`**.
3. Cuando termine la descarga, pulsa **Instalar**. Si el TV lo bloquea, permite a Downloader instalar apps desconocidas y vuelve a intentarlo.
4. Abre GlucoVista, acepta el aviso y conecta tu cuenta.

En un TV LG (webOS), Samsung (Tizen) o Apple TV no se puede instalar: necesitas conectar un equipo con Android TV o Google TV.

### 📱 En un teléfono o tablet Android

1. Desde el teléfono, toca **[Descargar GlucoVista](https://github.com/hleivac/glucovista/releases/latest/download/GlucoVista.apk)**.
2. Abre el archivo descargado. Si Android lo pide, permite instalar apps desconocidas.
3. Toca **Instalar**, abre GlucoVista, acepta el aviso y conecta tu cuenta.

### Qué necesitas para ver la glucosa

- **FreeStyle Libre:** el sensor conectado al celular de quien lo usa, con la app oficial, internet y LibreLinkUp activado para compartir. En GlucoVista se entra con la cuenta de **seguidor** de LibreLinkUp. El TV no se conecta al sensor: recibe los datos por internet.
- **Nightscout:** la dirección de tu sitio y, si lo pide, un token.

¿Solo quieres mirar cómo es? Elige el modo **DEMO**, con datos simulados.

### Para seguir viendo la glucosa con otra app

En un TV con Android 13 o anterior, o sin Picture-in-Picture, se usa una ventana flotante que necesita un permiso que se da una sola vez y que en muchos TV requiere un computador (ADB): [ver cómo](manual/instalacion-android.md#seguir-viendo-la-glucosa-con-otra-app-miniatura). La pantalla completa funciona sin él.

En un teléfono o tablet, al terminar se activa la **notificación con la glucosa** (el valor queda en la barra). La miniatura automática al salir viene activada solo en TV y se cambia en Ajustes.

> Descarga GlucoVista solo desde estos enlaces o desde [Releases](https://github.com/hleivac/glucovista/releases), no desde copias reenviadas.

### ESP32 y actualizaciones

**ESP32:** graba el `.bin` desde el navegador y configúrala desde el celular: [guía del ESP32](manual/esp32.md).

**Actualizaciones:** desde la 2.4.0 la app puede buscar e instalar versiones nuevas publicadas en GitHub (Ajustes → Actualizaciones; nunca instala nada sin que lo pidas). Más [detalles](manual/instalacion-android.md#actualizaciones-desde-la-app).

> ¿Vienes de la 2.2.0 o anterior? La firma cambió en la 2.3.0: [desinstala una vez antes de actualizar](manual/instalacion-android.md#actualizar-desde-la-220-o-anterior-una-sola-vez).

## Documentación

- [Instalar en Android](manual/instalacion-android.md): TV, control remoto, miniatura, teléfono y notificación.
- [Qué muestra y fuentes de datos](manual/uso.md)
- [Personalización](manual/personalizacion.md)
- [Alertas](manual/alertas.md)
- [ESP32](manual/esp32.md)
- [Privacidad y seguridad](manual/seguridad.md)
- [Desarrollo](manual/desarrollo.md): compilar, probar y estructura del código.

## Licencia

© 2026 hleivac. Software libre bajo la [GNU GPL v3 o posterior](LICENSE), sin ninguna garantía. Los componentes de terceros conservan sus licencias: ver [avisos de terceros](THIRD_PARTY_NOTICES.md). Las contribuciones se aceptan bajo la misma licencia.
