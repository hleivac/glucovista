# Qué muestra y fuentes de datos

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

# Fuentes de datos

- **LibreLinkUp**: usa una **cuenta de seguidor** (la que recibe la invitación del paciente desde la app LibreLink), **no** la cuenta principal del paciente. Si LibreLinkUp pide aceptar términos nuevos, abre una vez la app oficial LibreLinkUp con esa cuenta y acéptalos. La región puede quedar en «Automática / Global». GlucoVista no está afiliada a Abbott y no usa una API oficial: un cambio en el servicio puede dejarla sin datos.
- **Nightscout**: la dirección de tu sitio (con o sin `https://`, con o sin `/` final) y, si lo usas, un token de solo lectura. Por seguridad, el token **solo se envía por `https://`** o por `http://` dentro de la red local (192.168.x.x, 10.x.x.x, 172.16–31.x.x o nombres `.local`); la app avisa si escribes `http://`.
- Si cambias el correo o la región de LibreLinkUp, o la dirección de Nightscout, **hay que escribir la contraseña o el token de nuevo**: un secreto guardado nunca se envía a un destino distinto. Al cambiar de fuente se borran la contraseña, el token y la sesión de la fuente anterior.
- **Ajustes → Olvidar cuenta** borra del equipo el correo, la contraseña, el token, la sesión y el nombre del paciente (conserva la apariencia y las alertas) y vuelve al asistente.
- **DEMO**: datos simulados, sin cuenta, con escenarios (en rango, baja, urgente baja, alta, urgente alta, sin datos recientes y un ciclo que los recorre). La pantalla muestra «DEMO · datos simulados» todo el tiempo.

GlucoVista consulta como máximo una vez por minuto.

---
[← Volver al README](../README.md) · [Índice de la documentación](README.md)

