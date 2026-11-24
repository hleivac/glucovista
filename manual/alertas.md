# Alertas sonoras (Menú → Alertas)

> Las alertas de GlucoVista son un **complemento**: no reemplazan las alarmas del sensor, del lector ni de la app oficial. Mantén siempre activadas esas alarmas.

- **Tipos** (cada uno se activa por separado): **urgente baja** (activada por defecto), baja, alta, urgente alta, **sin datos** (tras 10 a 60 min sin una lectura vigente) y **caída rápida** (flecha hacia abajo o doble).
- **Sonidos** generados por la propia app (insistente, suave, campana, descendente, aviso corto) o **un sonido del sistema** elegido con el selector de Android. Botón **Probar** y **volumen** propio. Suenan por el canal de **alarma**, así que no dependen del volumen multimedia.
- **Repetición** mientras la alerta siga activa (cada 5 min a cada 2 h). Para no sonar de más, hay un margen de 5 mg/dL antes de dar por terminada una alerta, y un solo sonido cubre todas las alertas que tocaban a la vez.
- **Silenciar**: botón grande **«Silenciar 30 min»** (con foco, se pulsa con OK en el control remoto) y también 15 o 60 min; en el teléfono, la notificación de la alerta tiene la acción **«Silenciar 30 min»**.
- **Horario de silencio** (por ejemplo 23:00–07:00): calla todas las alertas **salvo la urgente baja, que nunca se silencia por horario**.
- La pantalla muestra la alerta activa con los colores del rango, respetando el estilo, el alto contraste y las unidades.
- Las alertas se deciden en el código nativo después de cada lectura (pantalla, ventana flotante y notificación). **Una lectura inválida, vieja o con fecha futura nunca dispara alertas de rango**; solo cuenta para la alerta «sin datos».
- **En TV no hay alertas con la pantalla apagada.** En teléfonos, sin la opción siguiente, tampoco: la app no consulta con la pantalla apagada.
- **Alertas con la pantalla apagada** (teléfonos, apagado por defecto): con la «Notificación con la glucosa» activa, consulta cada unos 5 minutos aunque la pantalla esté apagada, con una alarma del sistema y un bloqueo parcial de reposo de 40 s como máximo por consulta. **Gasta más batería**, y Android puede retrasar las consultas cuando el teléfono lleva rato en reposo.

---
[← Volver al README](../README.md) · [Índice de la documentación](README.md)

