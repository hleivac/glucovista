# Alertas sonoras (Menú → Alertas)

> Las alertas de GlucoVista son un **complemento**: no reemplazan las alarmas del sensor, del lector ni de la app oficial. Mantén siempre activadas esas alarmas.

- **Tipos** (cada uno se activa por separado): **urgente baja** y **sin datos** (activadas por defecto), baja, alta, urgente alta y **caída rápida** (flecha hacia abajo o doble). «Sin datos» suena tras 10 a 60 min sin una lectura vigente (20 por defecto): avisa si se corta la red, el sensor o el servicio, que de otro modo solo se vería en la pantalla. En instalaciones nuevas viene encendida; si actualizas y ya habías guardado tus alertas, se mantiene lo que tenías.
- **Sonidos** generados por la propia app (insistente, suave, campana, descendente, aviso corto) o **un sonido del sistema** elegido con el selector de Android. Botón **Probar** y **volumen** propio. Suenan por el canal de **alarma**, así que no dependen del volumen multimedia.
- **Repetición** mientras la alerta siga activa (cada 5 min a cada 2 h). Para no sonar de más, hay un margen de 5 mg/dL antes de dar por terminada una alerta, y un solo sonido cubre todas las alertas que tocaban a la vez.
- **Entendido** (botón grande, con foco: se pulsa con OK en el control remoto): apaga el sonido y la alerta **no vuelve a sonar hasta que termine ese episodio**; si la glucosa sale del rango de alerta y luego vuelve a entrar, es un episodio nuevo y suena otra vez. **Excepción: urgente baja.** Si 30 minutos después sigue en urgente baja, vuelve a sonar (cada 5 min, o lo que hayas elegido) hasta que la confirmes otra vez. Así nadie la apaga medio dormido y se olvida.
- **Silenciar**: **«Silenciar 30 min»**, 15 o 60 min. Calla todas las alertas durante ese tiempo, aunque empiece una nueva. En el teléfono, la notificación de la alerta tiene las acciones **«Entendido»** y **«Silenciar 30 min»**.
- **Horario de silencio** (por ejemplo 23:00–07:00): calla todas las alertas **salvo la urgente baja, que nunca se silencia por horario**.
- La pantalla muestra la alerta activa con los colores del rango, respetando el estilo, el alto contraste y las unidades.
- Las alertas se deciden en el código nativo después de cada lectura (pantalla, ventana flotante y notificación). **Una lectura inválida, vieja o con fecha futura nunca dispara alertas de rango**; solo cuenta para la alerta «sin datos».
- **En TV no hay alertas con la pantalla apagada.** En teléfonos, sin la opción siguiente, tampoco: la app no consulta con la pantalla apagada.
- **Alertas con la pantalla apagada** (teléfonos, apagado por defecto): con la «Notificación con la glucosa» activa, consulta cada unos 5 minutos aunque la pantalla esté apagada, con una alarma del sistema y un bloqueo parcial de reposo de 40 s como máximo por consulta. **Gasta más batería**, y Android puede retrasar las consultas cuando el teléfono lleva rato en reposo.

---
[← Volver al README](../README.md) · [Índice de la documentación](README.md)

