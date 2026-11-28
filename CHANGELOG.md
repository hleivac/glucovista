# Cambios

Cada versión publicada lleva estas notas en su release de GitHub y en `glucovista-version.json` (ver `tools/publicar-release.sh`). La sección de cada versión empieza con `## X.Y.Z` y su texto es el que muestra la app al ofrecer la actualización: conviene que sea breve.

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
