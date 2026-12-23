# Cambios

Cada versión publicada lleva estas notas en su release de GitHub y en `glucovista-version.json` (ver `tools/publicar-release.sh`). La sección de cada versión empieza con `## X.Y.Z` y su texto es el que muestra la app al ofrecer la actualización: conviene que sea breve.

## 2.6.0
- **Moverse sin el menú** en el teléfono: desliza a la derecha para «Cómo fue la noche», a la izquierda para el resumen del día y hacia arriba para Familia (el gesto contrario vuelve); hacia abajo pide una lectura nueva. La **lámpara** junto al menú abre el modo velador y tocar los días del sensor abre «Sensor y bomba».
- **Pestañas en la TV**: con ▼ en el control aparecen abajo (Ahora, Resumen, Noche, Sensor, Familia, Velador y Menú); ◀ ▶ eligen y OK abre.
- **Imagen de perfil**: 20 dibujos (para todas las edades y de animales y personajes) o las iniciales, antes del nombre y en Familia, con un anillo del color del rango. Se guarda solo en el equipo.
- La alerta **«Sin datos»** viene encendida en instalaciones nuevas (a los 20 min). Si actualizas, se mantiene lo que tenías; conviene encenderla en Menú → Alertas.

## 2.5.1
- Nuevas vistas en el menú: **Resumen del día** (tiempo en rango, bajas y el gráfico del día), **Cómo fue la noche** (lo que pasó entre la hora de dormir y la mañana), **Sensor y bomba** (cuándo vence el sensor y hasta cuándo alcanza el reservorio), **Familia** (todas las personas que sigue tu cuenta de LibreLinkUp y hasta 4 con su propio Nightscout) y **Modo velador** (pantalla mínima y tenue que se enciende en naranja si baja). Para ver días y noches completos puedes encender **Menú → Historial guardado**: las lecturas (hasta 50 h) quedan cifradas solo en el equipo. Viene apagado.
- Las vistas son pantallas completas con composición propia en vertical y horizontal: barras por hora del día, curva de la noche con las bajas sombreadas y «Lo que pasó», tarjetas de sensor, reservorio y batería, tarjetas de Familia del color de su rango con minigráfico, y un velador cálido con reloj. Siguen el tema elegido (claro u oscuro, paleta y estilo).
- Los diálogos (menú, Ajustes, Apariencia…) y las vistas llevan la firma del estilo elegido: degradado y vidrio en Brisa, resplandor en Aurora, paneles translúcidos en Capas, degradado inferior en Curva y bordes de instrumento en Instrumento. Antes se veían iguales con cualquier estilo.
- **Widgets** para la pantalla de inicio del teléfono: «Glucosa» (2×2) y «Glucosa con gráfico» (4×2), con la cabecera del rango en urgencia («URGENTE BAJA») y «Sin datos» si la lectura es vieja; se repintan solos cuando la lectura deja de ser reciente.
- Privacidad: el historial de lecturas **viene apagado**; al encenderlo se guarda cifrado solo en el equipo, sin respaldos, y se borra al apagarlo, con «Olvidar cuenta» o al cambiar de persona. Las personas de Familia (nombre, dirección y token) también van cifradas.
- Correcciones: «Acerca de» mostraba 2.5.0; elegir otra persona en Familia ya no deja el nombre de la anterior ni mezcla su historial, y no congela la pantalla mientras cambia.
- Datos extra bajo el número: **delta** junto a la tendencia, **día del sensor** con LibreLinkUp (resaltado desde el día 14) e **IOB, COB, reservorio y batería de la bomba** con Nightscout (Loop, AAPS u OpenAPS y bombas como Medtronic por CareLink). Solo aparecen si la fuente los entrega y, los de la bomba, si son de los últimos 30 min. También en la ESP32.
- Gráfico en detalle con el mismo lenguaje del mini gráfico de cada estilo: banda tenue del rango, límites punteados, línea del color de acento, puntos de color solo fuera de rango y la última lectura marcada. Curva agrega el área bajo la línea y Brisa, el achurado y el halo. Se quitaron los bordes de colores que dejaban las bandas.
- Movimiento: los diálogos crecen desde lo que los abrió y vuelven al cerrarse; tocar el mini gráfico abre el gráfico grande desde la tarjeta; al guardar la apariencia, la vista previa pasa a ser la tarjeta principal; el número cambia con un fundido cruzado; con el control remoto lo enfocado se amplía; detrás de los diálogos la pantalla se desenfoca (en los equipos que lo soportan). Se respeta «reducir movimiento» del sistema.
- Las horas que elijas en el gráfico grande (3, 6 o 12) quedan guardadas y las usa también el gráfico de la pantalla principal.
- Brisa: los datos extra van en **tarjetas** bajo el número (IOB, COB, bomba y día del sensor; en ámbar si conviene atenderlas), el delta va bajo la flecha y la tarjeta del gráfico trae su propio selector de 3, 6 o 12 horas.
- Nuevo estilo **Brisa** en Apariencia (temas «Brisa» y «Brisa noche»): fondo con un degradado suave, número grande del color del rango y un gráfico amplio de 3 horas con las zonas fuera de rango achuradas. Es el estilo con que parte una instalación nueva (Brisa noche). Al actualizar, si tu apariencia seguía exactamente la de fábrica (Material oscuro, sin otros cambios), pasa una vez a Brisa noche; si habías elegido otra cosa, se mantiene. Las horas del gráfico ya no se salen de la tarjeta.
- «Considerar el dato viejo después de» ahora es automático según la fuente: 5 min con LibreLinkUp y 10 con Nightscout. Con Nightscout el valor ya no se pone gris un rato antes de cada lectura nueva. Al actualizar se respeta el valor que ya tenías (también 5): el automático aplica a instalaciones nuevas y lo que elijas queda fijo. La ESP32 hace lo mismo (campo vacío = automático).

## 2.5.0
- Alertas: nuevo botón «Entendido» (también en la notificación). Apaga la alerta hasta que termine el episodio; la urgente baja vuelve a sonar a los 30 min si sigue baja.
- Cuatro estilos nuevos en Apariencia: Aurora, Instrumento (dial), Capas y Curva (las 3 horas detrás del número). Funcionan en claro y oscuro y con todas las paletas.
- La miniatura (Picture-in-Picture) también usa el estilo elegido.
- Teléfonos: si la miniatura se abría sola al salir y tienes la notificación con la glucosa, se apaga una sola vez (con aviso). Si cierras la miniatura con la cruz, la app pregunta si quieres que no se abra sola.
- Corregido un relleno sobrante en los arcos del indicador de rango.
- Al guardar la apariencia se vuelve a la pantalla principal y el cambio se ve enseguida.
- La atenuación de Velador (75 %, siempre) es parte de ese tema: al dejarlo por cualquier camino (otro tema, estilo, modo o paleta) se quita. También se corrige en quienes quedaron con ella fijada desde una versión anterior, al guardar la apariencia.
- Apariencia avisa cuando la pantalla principal está atenuada («Atenuar la pantalla» queda debajo de los menús, así que solo se nota al cerrarlos) y permite quitarla ahí mismo. El deslizador «Intensidad» pasa a llamarse «Cuánto oscurece».

## 2.4.1
- Aviso inicial y «Acerca de» más claros: proyecto no oficial, sin afiliación con Abbott ni Nightscout; LibreLinkUp se consulta sin una API oficial y puede dejar de funcionar.
- Se aclara que la app también se conecta a GitHub para buscar actualizaciones.
- Menú → Alertas avisa cuándo no suenan con la pantalla apagada.

## 2.4.0
- Actualizaciones desde la app con GitHub Releases: búsqueda automática una vez al día (o solo manual), aviso discreto cuando hay una versión nueva y «Descargar e instalar» con verificación de suma SHA-256, paquete, versión y firma antes de instalar.
- Ajustes → Actualizaciones: Automático o Solo manual, y botón «Buscar actualizaciones».
- Ventana flotante: seis posiciones (arriba o abajo, a la izquierda, al centro o a la derecha), distancia al borde ajustable y «Probar en pantalla». Ahora aparece por defecto arriba a la izquierda.

## 2.3.2
- En teléfonos y tablets la notificación con la glucosa viene activada al terminar el primer uso (en Android 13+ se explica antes de pedir el permiso).
- Nuevo ajuste «Miniatura automática al salir»: activado en TV, desactivado en teléfonos. «Modo miniatura ahora» sigue en el menú.

## 2.3.1
- Ventana flotante rediseñada: compacta, translúcida, con el número en el color del rango y una columna con el rango y la antigüedad.
- Apariencia → Ventana flotante: tamaño, opacidad y esquina, con vista previa en vivo.

## 2.3.0
- Contraseña y tokens cifrados con el almacén de claves de Android; sin respaldos ni transferencias de las preferencias; «Olvidar cuenta».
- Alertas sonoras: urgente baja, baja, alta, urgente alta, sin datos y caída rápida, con repetición, silenciar y horario de silencio.
- Correcciones de una revisión de seguridad; APK firmada con una llave privada nueva (requiere desinstalar una vez desde la 2.2.0).

## 2.2.0
- Personalización: modo claro, oscuro o automático; estilos Material You e iPhone; alto contraste; paletas estándar, daltonismo, pastel o propia; temas predefinidos y código para compartir.
- Tamaño del número y unidades mg/dL o mmol/L.

## 2.1.0
- Interfaz Material You con el color del rango.
- Compatible con Android 5.0 y su WebView de fábrica; protección contra pantalla quemada y opción de abrir al encender el equipo.

## 2.0.0
- Primera versión: pantalla de glucosa para TV Android, teléfonos y tablets, con LibreLinkUp, Nightscout o DEMO.
- Miniatura (Picture-in-Picture o ventana flotante), notificación con la glucosa y firmware para la pantalla ESP32 «Cheap Yellow Display».
