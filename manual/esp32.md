# ESP32 «Cheap Yellow Display»

Una pantalla de velador autónoma, sin teléfono ni TV.

## Comprar

Busca **ESP32-2432S028R** («Cheap Yellow Display», pantalla táctil de 2,8″, 320×240). Hay dos versiones:

| Placa | Pantalla | Archivo |
|---|---|---|
| Un puerto micro-USB (la más común) | ILI9341 | `esp32/bin/glucovista-cyd.bin` |
| Dos puertos (micro-USB + USB-C) | ST7789 | `esp32/bin/glucovista-cyd2usb.bin` |

Si no sabes cuál tienes, prueba primero `glucovista-cyd.bin`; si la imagen sale mal, graba la otra.

## Grabar (desde el navegador)

1. Abre **https://espressif.github.io/esptool-js/** en **Chrome o Edge** de un computador.
2. Conecta la placa por USB, pulsa **Connect** y elige el puerto (si no aparece, instala el controlador USB-serie CH340/CP210x).
3. En **Flash Address** escribe `0x0`, elige el archivo `.bin` y pulsa **Program**.
4. Al terminar, pulsa el botón **RST** de la placa.

## Configurar

1. La primera vez la placa crea la red WiFi **`GlucoVista-XXXX`** con una **clave propia de cada placa**, que se genera al primer arranque y **aparece en la pantalla** (ya no hay una clave fija). Conéctate con el celular y abre **http://192.168.4.1**.
2. Elige tu WiFi (solo 2,4 GHz), la fuente (LibreLinkUp o Nightscout) con sus datos, el nombre, la zona horaria y los rangos. **Guardar y reiniciar**. El portal revisa todo antes de guardar (rangos en orden, región y zona de una lista, dirección de Nightscout válida) y, si cambias el correo, la región o la dirección, pide la clave o el token de nuevo. Los minutos para marcar la lectura como antigua pueden quedar **vacíos (automático)**: 5 con LibreLinkUp y 10 con Nightscout.
3. Uso: **toque corto** en la pantalla (o botón BOOT) = modo noche; **mantener 4 segundos** = volver a la configuración.
4. Si los colores se ven en negativo o el rojo sale azul, en la configuración hay opciones para invertir colores e intercambiar rojo/azul; también se puede girar la pantalla 180°.
5. **Datos extra**, como en la app: el **delta** (cambio cada 5 min) bajo la flecha y, en la línea de abajo, el **día del sensor** con LibreLinkUp y el **IOB, COB, reservorio y batería de la bomba** con Nightscout (Loop, AAPS u OpenAPS y bombas como Medtronic por CareLink). Se ven en ámbar si conviene atenderlos (sensor desde el día 14, reservorio bajo 20 U, batería 20 % o menos). Los que la fuente no entrega no aparecen, y los de la bomba solo si son de los últimos 30 min.
6. **Pitidos** (opcional, apagado por defecto): con un parlante pequeño en el conector **SPEAK** (GPIO 26), tres pitidos en cada consulta con **urgente baja vigente** y un pitido largo cada 5 min **sin datos recientes**. Son un complemento: no reemplazan las alarmas oficiales.
6. **Borrar todo** (al final del portal): borra la red WiFi, las cuentas, las claves y los ajustes, y genera una clave de portal nueva. Úsalo antes de regalar o desechar la placa: la memoria de la placa **no está cifrada** y alguien con el equipo en la mano podría leer la clave WiFi y la de LibreLinkUp.

La pantalla se redibuja aparte de la red: aunque una consulta quede colgada, el valor pasa a «Sin datos recientes» a tiempo. Una lectura con fecha futura se considera vieja.

Más detalles técnicos en [`esp32/README.md`](../esp32/README.md).

---
[← Volver al README](../README.md) · [Índice de la documentación](README.md)

