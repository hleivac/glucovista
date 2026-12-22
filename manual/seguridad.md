# Privacidad y seguridad

- Sin publicidad, analítica ni telemetría. La app solo se conecta al servidor de datos que configures y, para buscar actualizaciones, a GitHub (ver abajo).
- **Credenciales cifradas** con el almacén de claves del equipo (Android Keystore): la contraseña de LibreLinkUp, el token de Nightscout y el token de sesión se guardan cifrados con **AES-256-GCM** (Android 6 o superior) o con una llave **RSA-2048** que envuelve una clave AES (Android 5.x). Las versiones anteriores se migran solas al primer arranque. Si el almacén se reinicia (por ejemplo al cambiar el bloqueo de pantalla en algunos equipos), la app lo explica y pide escribir la contraseña de nuevo; nunca deja secretos en texto plano.
- **Historial en el equipo** (2.5.1): **viene apagado** y solo se guarda si lo enciendes en **Menú → Historial guardado**. Entonces, para el resumen del día, la noche y el consumo del reservorio se guardan hasta **50 horas de glucosa y 5 días del reservorio**, **cifrados** con la misma llave del almacén de claves. Nunca salen del equipo (GlucoVista no tiene servidor), no se incluyen en respaldos y se borran ahí mismo (apagarlo borra todo y deja de guardar), con «Borrar el historial guardado», con **Olvidar cuenta**, al cambiar de cuenta o de persona, o al desinstalar la app. Las personas extra de **Familia** (nombre, dirección y token) también van cifradas.
- **Sin respaldos ni transferencias**: `allowBackup="false"` y reglas de exclusión para Android 6–11 y 12+; las preferencias no viajan a la nube ni a un equipo nuevo.
- La interfaz nunca recibe la contraseña de vuelta (se muestra «(sin cambios)»). Un secreto guardado no se envía a un destino distinto (correo, región o dirección nuevos) y al cambiar de fuente o con **Olvidar cuenta** se borran. La sesión de LibreLinkUp se asocia a la cuenta con un HMAC con sal aleatoria del equipo.
- Nada de secretos en registros (`verify.sh` comprueba que no hay llamadas a `android.util.Log`).
- HTTPS validado con las autoridades del **sistema** (nunca las instaladas por el usuario); en Android 5–7.0 se suman solo las raíces ISRG. El token no viaja por `http://` fuera de la red local.
- Respuestas hostiles acotadas: JSON con profundidad máxima, cuerpo máximo de 512 KB, plazo total de 25 s por consulta, valores imposibles (NaN, 0, > 700) o fechas futuras descartados.
- La interfaz tiene una política de seguridad de contenido (CSP) que impide ejecutar código que no venga de la propia app, y la actividad usa `taskAffinity=""` (contra el secuestro de tareas en Android < 11).
- APK firmada con la llave privada del dueño (huella en [Instalar en Android → Actualizar desde la 2.2.0](instalacion-android.md#actualizar-desde-la-220-o-anterior-una-sola-vez)).
- **Actualizaciones desde la app** (2.4.0):
  - **Qué se envía a GitHub**: solo la petición de la última versión publicada (`GET https://api.github.com/repos/hleivac/glucovista/releases/latest`, con un User-Agent «GlucoVista/versión (Android nivel)»), y, si la pides, la descarga de la APK. Ningún dato de salud, cuenta, nombre ni identificador del equipo; sin credenciales. GitHub ve la dirección IP, como cualquier página web.
  - Automática como máximo **una vez al día** al abrir o volver a la app (sin tareas en segundo plano ni alarmas); se puede dejar en **Solo manual** en Ajustes → Actualizaciones. Si GitHub limita las consultas (403/429), espera hasta el día siguiente.
  - Solo HTTPS y solo `api.github.com`, `github.com`, `objects.githubusercontent.com` y `release-assets.githubusercontent.com`; cada redirección se verifica a mano. Plazo total, máximo 25 MB y el tamaño publicado; la descarga queda en la caché privada de la app y se borran las viejas.
  - Antes de instalar se comprueban: SHA-256, paquete `com.glucovista.app`, versión más nueva que la instalada (nunca se baja de versión), **certificado idéntico al de la app instalada** y al publicado, y `minSdk`. Si falla algo, el archivo se borra y no se instala.
  - Nunca se instala nada sin que lo pidas («Descargar e instalar»); Android además pide su propia confirmación.
- ESP32: portal con clave propia de cada placa, secretos que no se muestran, validación de todo lo que se guarda y «Borrar todo». La memoria de la placa no va cifrada (ver arriba).

---
[← Volver al README](../README.md) · [Índice de la documentación](README.md)

