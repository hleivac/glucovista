# Personalización (Menú → Apariencia)

Todo se ve en **vista previa en vivo** antes de guardar (se puede previsualizar cada rango y el estado sin datos) y se guarda en el equipo. La ventana flotante y la notificación respetan la paleta, el modo claro/oscuro, el alto contraste y las unidades.

- **Modo**: Oscuro, Claro o **Automático**. En Android 10 o superior, Automático sigue el modo oscuro del sistema y cambia en vivo. En Android 9 o anterior usa un horario: claro de 07:00 a 20:00, con horas editables.
- **Estilo**: **Material You** (tarjetas tonales con el color dinámico del rango) o **iPhone (iOS)**: títulos grandes, listas agrupadas con separadores finos, interruptores verdes, control segmentado, hojas con asa y barras sólidas. Ambos tienen versión clara y oscura y usan las fuentes del sistema (no se descarga nada).
  Desde la 2.5 hay cuatro diseños más, que usan los colores de Material You y cambian la pantalla principal:
  - **Aurora**: fondo oscuro con un resplandor del color del rango detrás del número.
  - **Instrumento**: el número va dentro de un dial de 270° con los cinco rangos y un marcador en el valor actual (reemplaza la tarjeta «Rango»).
  - **Capas**: paneles translúcidos sobre un degradado que toma el color del rango.
  - **Curva**: la curva de las últimas 3 horas ocupa el fondo, detrás del número (sin columna lateral).
  - **Brisa** (el estilo con que parte una instalación nueva, en modo oscuro: «Brisa noche»): claro y despejado. Degradado suave del color del rango, número grande alineado a la izquierda y del color del rango, píldora «● En rango» arriba, tarjetas con los datos extra (IOB, COB, bomba y día del sensor, cuando la fuente los entrega), el delta bajo la flecha y un gráfico amplio con su selector de 3, 6 o 12 horas, con las zonas fuera de rango achuradas, los límites con su valor y las horas. Pensado primero para el modo claro; también tiene versión oscura.

  Los cuatro funcionan en modo claro y oscuro, con todas las paletas y en mg/dL o mmol/L. Con **alto contraste** se muestra el estilo Material normal, porque ahí manda la legibilidad. En la **miniatura** (Picture-in-Picture) cada diseño tiene una versión reducida: Instrumento cambia el dial por una barra del color del rango. La ventana flotante no cambia.
- **Alto contraste** (se combina con cualquier estilo y modo): fondo negro o blanco puro, textos sin grises, bordes gruesos y foco aún más marcado; todos los textos superan 7:1. El dato viejo se sigue distinguiendo sin el rayado: tachado grueso, borde punteado y letrero.
- **Colores de los rangos**:
  - *Estándar*.
  - *Daltonismo*: basada en Okabe-Ito, apta para deuteranopía, protanopía y tritanopía. Además muestra un ícono en el chip: ⌄⌄ urgente baja, ⌄ baja, ○ en rango, ⌃ alta, ⌃⌃ urgente alta.
  - *Pastel*: colores suaves.
  - *Propia*: un color por rango desde muestras o un código #RRGGBB. Avisa si un color tiene poco contraste con el fondo o se parece demasiado a otro rango, y ajusta solo el tono del texto y de las tarjetas para que siempre se lea.

  El color dinámico de Material You se deriva de la paleta elegida.
- **Temas predefinidos** (un toque): Noche Material, Día Material, iPhone oscuro, iPhone claro, Aurora, Instrumento, Capas, Curva, Brisa, Brisa noche, Alto contraste, Daltonismo y Velador (pastel y pantalla muy atenuada).
- Si la pantalla principal está atenuada (Velador o **Ajustes → Atenuar la pantalla**), Apariencia lo avisa arriba con un botón **Quitar la atenuación**. La atenuación no se ve dentro de los menús: aparece al cerrarlos, aunque el brillo del teléfono esté al máximo.
- **Compartir el tema**: un código corto (por ejemplo `GV1-MOE0AG-OU`) que copia estilo, modo, paleta (con los colores propios), contraste, tamaño y unidades a otro equipo. Antes de aplicarlo se revisa que esté completo y bien escrito.
- **Tamaño del número**: Automático, Grande (quita la columna lateral) o Enorme. El número nunca toca la flecha.
- **Unidades**: mg/dL o **mmol/L** (con un decimal y coma: 6,2). Los rangos se editan en la unidad elegida, pero se guardan en mg/dL sin perder exactitud.

## Ventana flotante (Apariencia → Ventana flotante)

La tarjeta que queda sobre otras apps en los equipos sin Picture-in-Picture (ver [Instalación en Android](instalacion-android.md#seguir-viendo-la-glucosa-con-otra-app-miniatura)). Desde la 2.3.1 es una tarjeta **compacta y translúcida**:

![Ventana flotante sobre fondos de colores y claros](img/ventana-flotante.png)

- A la izquierda el **número grande y la flecha** (letra condensada en negrita, cifras de ancho fijo); a la derecha una **columna de dos líneas**: el rango arriba y la antigüedad abajo. La tarjeta mide justo su contenido, sin huecos; el tamaño mediano ocupa alrededor de la mitad que la ventana anterior.
- **Fondo de vidrio**: casi negro (casi blanco en modo claro) y translúcido, con un **borde fino** y una **barra de acento** del color del rango. El número va en el color del rango; el resto del texto, en blanco o gris claro. El texto siempre es opaco y lleva una sombra suave para leerse sobre carátulas claras o muy coloridas.
- **Sin datos recientes**: el mismo vidrio, el número gris tachado y «Sin datos · hace X min».
- **Alerta activa**: el borde queda sólido y más grueso (sin animaciones, para no gastar en equipos lentos).
- **Alto contraste**: fondo opaco negro o blanco puro y borde grueso; con dato viejo, borde punteado.
- Respeta la paleta, el modo claro u oscuro y las unidades.

Ajustes, con **vista previa en vivo** a tamaño real sobre un fondo de ejemplo (se puede cambiar el rango que se previsualiza arriba):

| Ajuste | Opciones | Por defecto |
|---|---|---|
| Tamaño | Pequeño · Mediano · Grande | Mediano |
| Opacidad del fondo | 40 % a 100 % | 72 % |
| Posición | Seis anclas: arriba o abajo × izquierda, centro o derecha | **Arriba izquierda** (desde la 2.4.0) |
| Distancia al borde | 0 % a 25 % del ancho (lateral) y del alto (superior o inferior), en pasos de 0,5 % | Zona segura del equipo |

- **Posición**: una cuadrícula de 3 × 2 (se recorre con las flechas del control remoto). Por defecto, la distancia al borde respeta la **zona segura del TV** (3,5 % del ancho y 4 % del alto); en teléfonos deja ver la barra de estado arriba y la de navegación abajo. Con los deslizadores puedes alejarla hasta 25 % o bajarla a 0 % para pegarla al borde; «Volver a la zona segura» deshace el ajuste fino. La ventana **nunca sale de la pantalla**: si no cabe, se recorta la distancia. En las posiciones centradas no hay distancia lateral.
- La vista previa muestra **la pantalla de este equipo a escala** (16:9 en TV, alta en un teléfono vertical) con la ventana en su posición exacta.
- **Probar en pantalla** muestra la ventana flotante real unos 10 segundos con los ajustes de la vista previa (necesita el permiso «Mostrar sobre otras apps»; si falta, la app lo explica). En TV, durante la prueba, **las flechas mueven la ventana** en pasos de 1 %, **OK guarda** la posición y **Atrás** termina sin guardar.
- **Al actualizar desde la 2.3.x**: si nunca elegiste la posición (o tenías la antigua por defecto, arriba a la derecha), pasa a arriba a la izquierda; otra posición elegida se conserva. Desde la 2.4.0 se guarda si la elegiste tú.
- En **Picture-in-Picture** la posición la decide Android (en teléfonos se puede arrastrar con el dedo); estos ajustes son para la ventana flotante.
- Con la opacidad por defecto, los textos tienen un contraste de al menos 4,5:1 y el número de al menos 3:1 (texto grande) aunque detrás haya blanco o negro, en todas las paletas y modos. **Con menos de 70 %** el texto se apoya en su sombra (que se refuerza) para leerse sobre imágenes claras; la vista previa lo avisa.
- En teléfonos con Android 12 o superior, el sistema exige que una ventana que deja pasar los toques sea como máximo 80 % opaca, así que ahí todo (también el texto) queda un poco translúcido. En TV no hace falta y el texto se ve 100 % opaco.
- La vista compacta del Picture-in-Picture usa el mismo lenguaje: número condensado y columna lateral con el rango y la antigüedad.

Estos ajustes son propios de cada equipo: no forman parte del código para compartir el tema.

---
[← Volver al README](../README.md) · [Índice de la documentación](README.md)

