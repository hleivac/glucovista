# Personalización (Menú → Apariencia)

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
| Posición | Arriba izquierda · Arriba derecha · Abajo izquierda · Abajo derecha | Arriba derecha |

- El margen respecto del borde respeta la **zona segura del TV** (3,5 % del ancho y 4 % del alto). En teléfonos deja ver la barra de estado arriba y la de navegación abajo.
- Con la opacidad por defecto, los textos tienen un contraste de al menos 4,5:1 y el número de al menos 3:1 (texto grande) aunque detrás haya blanco o negro, en todas las paletas y modos. **Con menos de 70 %** el texto se apoya en su sombra (que se refuerza) para leerse sobre imágenes claras; la vista previa lo avisa.
- En teléfonos con Android 12 o superior, el sistema exige que una ventana que deja pasar los toques sea como máximo 80 % opaca, así que ahí todo (también el texto) queda un poco translúcido. En TV no hace falta y el texto se ve 100 % opaco.
- La vista compacta del Picture-in-Picture usa el mismo lenguaje: número condensado y columna lateral con el rango y la antigüedad.

Estos ajustes son propios de cada equipo: no forman parte del código para compartir el tema.

---
[← Volver al README](../README.md) · [Índice de la documentación](README.md)

