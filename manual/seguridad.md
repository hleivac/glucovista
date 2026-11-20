# Privacidad y seguridad

- Sin publicidad, analítica ni telemetría. La app solo se conecta al servidor de datos que configures.
- **Credenciales cifradas** con el almacén de claves del equipo (Android Keystore): la contraseña de LibreLinkUp, el token de Nightscout y el token de sesión se guardan cifrados con **AES-256-GCM** (Android 6 o superior) o con una llave **RSA-2048** que envuelve una clave AES (Android 5.x). Las versiones anteriores se migran solas al primer arranque. Si el almacén se reinicia (por ejemplo al cambiar el bloqueo de pantalla en algunos equipos), la app lo explica y pide escribir la contraseña de nuevo; nunca deja secretos en texto plano.
- **Sin respaldos ni transferencias**: `allowBackup="false"` y reglas de exclusión para Android 6–11 y 12+; las preferencias no viajan a la nube ni a un equipo nuevo.
- La interfaz nunca recibe la contraseña de vuelta (se muestra «(sin cambios)»). Un secreto guardado no se envía a un destino distinto (correo, región o dirección nuevos) y al cambiar de fuente o con **Olvidar cuenta** se borran. La sesión de LibreLinkUp se asocia a la cuenta con un HMAC con sal aleatoria del equipo.
- Nada de secretos en registros (`verify.sh` comprueba que no hay llamadas a `android.util.Log`).
- HTTPS validado con las autoridades del **sistema** (nunca las instaladas por el usuario); en Android 5–7.0 se suman solo las raíces ISRG. El token no viaja por `http://` fuera de la red local.
- Respuestas hostiles acotadas: JSON con profundidad máxima, cuerpo máximo de 512 KB, plazo total de 25 s por consulta, valores imposibles (NaN, 0, > 700) o fechas futuras descartados.
- La interfaz tiene una política de seguridad de contenido (CSP) que impide ejecutar código que no venga de la propia app, y la actividad usa `taskAffinity=""` (contra el secuestro de tareas en Android < 11).
- APK firmada con la llave privada del dueño (huella en [Instalar en Android → Actualizar desde la 2.2.0](instalacion-android.md#actualizar-desde-la-220-o-anterior-una-sola-vez)).
- ESP32: portal con clave propia de cada placa, secretos que no se muestran, validación de todo lo que se guarda y «Borrar todo». La memoria de la placa no va cifrada (ver arriba).

---
[← Volver al README](../README.md) · [Índice de la documentación](README.md)

