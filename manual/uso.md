# Qué muestra y fuentes de datos

Interfaz en estilo **Material You** (Material 3, tema oscuro): el esquema de color completo cambia según el rango, como el color dinámico de Android: verde en rango, ámbar si está baja, rojo si es urgente baja, amarillo si está alta y violeta si es urgente alta. Con dato viejo pasa a gris neutro.

- **Valor enorme** en mg/dL con **flecha de tendencia** (LibreLinkUp tiene 5 flechas; Nightscout también flechas dobles).
- **Antigüedad** («ahora», «hace 3 min»), **estado del rango** con color **y texto**, nombre del paciente, hora actual y fuente (LibreLinkUp / Nightscout / **DEMO**).
- **Indicador de rango** (arco segmentado con marcador) y una tarjeta con la curva de las últimas 3 horas. Al tocarla se abre el gráfico grande: lo que elijas ahí (3, 6 o 12 horas) queda guardado y también lo usa esta tarjeta.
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

# Fuentes de datos

- **LibreLinkUp**: usa una **cuenta de seguidor** (la que recibe la invitación del paciente desde la app LibreLink), **no** la cuenta principal del paciente. Si LibreLinkUp pide aceptar términos nuevos, abre una vez la app oficial LibreLinkUp con esa cuenta y acéptalos. La región puede quedar en «Automática / Global». GlucoVista no está afiliada a Abbott y no usa una API oficial: un cambio en el servicio puede dejarla sin datos.
- **Nightscout**: la dirección de tu sitio (con o sin `https://`, con o sin `/` final) y, si lo usas, un token de solo lectura. Por seguridad, el token **solo se envía por `https://`** o por `http://` dentro de la red local (192.168.x.x, 10.x.x.x, 172.16–31.x.x o nombres `.local`); la app avisa si escribes `http://`.
- Si cambias el correo o la región de LibreLinkUp, o la dirección de Nightscout, **hay que escribir la contraseña o el token de nuevo**: un secreto guardado nunca se envía a un destino distinto. Al cambiar de fuente se borran la contraseña, el token y la sesión de la fuente anterior.
- **Ajustes → «Considerar el dato viejo después de»**: desde cuántos minutos el valor se muestra gris como antiguo. Automático: **5 min con LibreLinkUp** (un dato por minuto) y **10 con Nightscout** (recibe un dato cada 5 min y tarda en subirlo; con 5 se pondría gris antes de cada lectura). Si mueves el valor queda fijo en lo que elijas, aunque cambies de fuente. Al actualizar desde la 2.5.0 se respeta el valor que tenías (también si era 5); el automático aplica a instalaciones nuevas.
- **Datos extra** (2.5.1), como chips bajo el número, solo cuando la fuente los entrega:
  - **Delta** junto a la tendencia (por ejemplo «estable · +3»): cuánto cambió respecto de la lectura anterior, llevado a 5 minutos. Necesita una lectura de hace 2,5 a 10 min, así que suele verse con Nightscout y no con LibreLinkUp (su historial viene cada 15 min).
  - **Sensor día N** (LibreLinkUp): días desde la activación del sensor. Desde el día 14 se resalta en ámbar con «cambio pronto». LibreLinkUp no dice si el sensor dura 14 o 15 días, por eso se muestra el día y no los días que quedan.
  - **IOB, COB, reservorio y batería de la bomba** (Nightscout): del estado que suben Loop, AAPS/OpenAPS o la bomba (Medtronic por CareLink, entre otras). Solo se muestran si el estado es de hace menos de 30 min. Reservorio bajo 20 U o batería de 20 % o menos se resaltan en ámbar. Si el token no tiene permiso para leer ese estado, la glucosa se muestra igual, sin estos datos.
- **Ajustes → Olvidar cuenta** borra del equipo el correo, la contraseña, el token, la sesión, el nombre del paciente, el historial guardado y las personas de Familia (conserva la apariencia y las alertas) y vuelve al asistente.
- **DEMO**: datos simulados, sin cuenta, con escenarios (en rango, baja, urgente baja, alta, urgente alta, sin datos recientes y un ciclo que los recorre). La pantalla muestra «DEMO · datos simulados» todo el tiempo.

GlucoVista consulta como máximo una vez por minuto.

# Vistas del menú (2.5.1)

LibreLinkUp y Nightscout entregan solo las últimas ~12 horas. Para ver días y noches completos, GlucoVista **puede guardar en el equipo las lecturas que va viendo** (hasta 50 horas, un punto cada 4 min, cifradas y solo en el equipo) mientras está abierta, en miniatura, con la ventana flotante o con la notificación activa. **Viene apagado**: se enciende en **Menú → Historial guardado** (o con el botón que ofrecen el resumen del día y la noche), y ahí mismo se apaga o se borra. Es de una sola persona: al cambiar de cuenta, de fuente o de persona empieza de cero, y «Olvidar cuenta» lo borra. Si falta un tramo, la vista lo dice («Hay datos desde las 07:10»).

- **Resumen del día**: de las 00:00 hasta ahora, el **% del tiempo en rango**, una barra con el tiempo en cada rango (con su duración), promedio, mínimo y máximo, cuántas bajas hubo y el gráfico del día. Es informativo: no reemplaza los informes del equipo de salud.
- **Cómo fue la noche**: la ventana de la noche es la misma de **Ajustes → Atenuar de noche** (por defecto 22:00 a 07:00). Muestra una frase («Trini pasó una noche tranquila», «tuvo una baja»…), % en rango, la más baja y la más alta, el gráfico y **lo que pasó**: cada baja o alta de 15 min o más (o que llegó a urgente) con su hora, el valor extremo y cuánto duró.
- **Sensor y bomba**: el **día del sensor** y cuándo vence (eliges si tu sensor dura 14 o 15 días), el **reservorio** con cuánto alcanza al ritmo de los últimos días (≈ U/día, sin contar las recargas; necesita unas 6 horas de datos) y la **batería de la bomba**. Lo que conviene atender sale en ámbar. El sensor viene de LibreLinkUp; la bomba, de Nightscout.
- **Familia**: varias personas en una pantalla, cada una con su número, flecha, rango y antigüedad (un dato viejo se ve tachado). Con LibreLinkUp aparecen **todas las personas que sigue tu cuenta**; al tocar una pasa a la pantalla principal (el historial guardado empieza de cero para ella y se borra el «Nombre a mostrar» de Ajustes, que era de la persona anterior). Además puedes **agregar hasta 4 personas con su propio Nightscout** (nombre, dirección y token opcional, que se guarda cifrado y nunca se muestra). Mientras la vista está abierta se actualiza cada minuto.
- **Modo velador**: pantalla mínima para el dormitorio: fondo negro, el número grande en un tono cálido y tenue, el nombre y la hora. Si la glucosa baja (o suena una alerta de baja o sin datos) **la pantalla se enciende en naranja**. Se sale tocando la pantalla o con cualquier tecla del control remoto (Atrás, OK…). Si la app se cierra en velador, vuelve a abrir en velador. La caja se mueve un poco cada minuto para no marcar la pantalla.

## Llegar a las vistas sin el menú

- **Teléfono o tablet:** en la pantalla principal, desliza **a la derecha** para «Cómo fue la noche», **a la izquierda** para el resumen del día y **hacia arriba** para Familia; **hacia abajo** pide una lectura nueva (como «Actualizar ahora»). La pantalla sigue al dedo y en el borde aparece a dónde lleva; si sueltas antes, vuelve a su lugar. El gesto contrario cierra la vista. Los gestos que empiezan en el borde de la pantalla se dejan al sistema (por ejemplo, el gesto «Atrás» de Android). La **lámpara** junto al menú abre el modo velador y tocar el **sensor** (el chip o la tarjeta con los días) o la **bomba** abre «Sensor y bomba».
- **Imagen de perfil:** en **Menú → Imagen de perfil** se elige un dibujo (10 para todas las edades y 10 de animales y personajes), las iniciales o ninguna. Aparece antes del nombre en la pantalla principal y, al tocarla, se cambia. En Familia cada persona lleva su imagen o sus iniciales, con un anillo del color de su rango; el botón **Imágenes** elige la de cualquiera. Se guarda solo en ese equipo, sin los nombres en claro.
- **TV:** abajo quedan las pestañas en reposo (íconos tenues). Con el control remoto, **▼** las abre, **◀ ▶** eligen entre Ahora, Resumen, Noche, Sensor, Familia, Velador y Menú, **OK** abre la vista y **▲** o **Atrás** las ocultan. Al volver de una vista, el foco queda en su pestaña; sin tocar el control, las pestañas vuelven solas a reposo a los 10 segundos. Las otras flechas (▲ ◀ ▶) llevan al botón de menú, como antes, y con una alerta en pantalla ▼ no le quita el foco.

# Widgets (teléfonos y tablets)

En la pantalla de inicio, mantén presionado un espacio vacío → **Widgets** → GlucoVista:

- **Glucosa** (2×2): nombre, hora de la lectura, número con flecha y una línea con el rango y el delta.
- **Glucosa con gráfico** (4×2): lo mismo más las últimas 3 horas con la banda del rango.

Usan los colores de la ventana flotante (rango, paleta, modo claro u oscuro y alto contraste) y un dato viejo se ve tachado con «Sin datos · hace N min». Tocar un widget abre GlucoVista. Se actualizan **con cada lectura** de la app, la ventana flotante o la **notificación con la glucosa** (con la pantalla encendida, cada minuto); sin ninguna de ellas, Android los actualiza cada 30 minutos. Para tenerlos siempre al día, deja activada la notificación. Android TV no tiene widgets.

---
[← Volver al README](../README.md) · [Índice de la documentación](README.md)

