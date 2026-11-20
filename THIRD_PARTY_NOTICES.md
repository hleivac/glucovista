# Avisos de terceros

GlucoVista se distribuye bajo la **GNU General Public License v3.0 o posterior** (ver `LICENSE`). Incluye o enlaza los siguientes componentes de terceros, todos con licencias compatibles con la GPL-3.0. Sus licencias originales siguen aplicando a esos componentes.

## App Android (`android/`, APK)

| Componente | Uso | Licencia |
|---|---|---|
| Certificados raíz ISRG Root X1 / X2 (Let's Encrypt), tomados del paquete público `certifi` (datos del programa de certificados raíz de Mozilla) | `android/assets/certs/`, para validar HTTPS en Android 5.0–7.0 | Mozilla Public License 2.0 |

La app no incluye otras librerías: usa solo el framework de Android y el WebView del sistema.

## Firmware ESP32 (`esp32/`, binarios en `esp32/bin/`)

| Componente | Versión | Licencia |
|---|---|---|
| Arduino core para ESP32 (Espressif) | 2.0.17 | LGPL-2.1 (núcleo Arduino); ESP-IDF y mbedTLS bajo Apache-2.0 |
| TFT_eSPI (Bodmer) | 2.5.43 | Mezcla FreeBSD y MIT (ver `license.txt` de la librería) |
| ArduinoJson (Benoît Blanchon) | 7.4.2 | MIT |
| XPT2046_Touchscreen (Paul Stoffregen) | — | MIT |
| Paquete de certificados raíz de Mozilla (`esp32/cert_bundle.h`), generado con `gen_crt_bundle.py` de ESP-IDF | — | Datos: MPL-2.0; herramienta: Apache-2.0 |

Los binarios `.bin` del ESP32 enlazan estas librerías de forma estática. Su código fuente está disponible en los repositorios oficiales de cada proyecto.

## Íconos y recursos gráficos

Los íconos, el banner de TV y las imágenes de GlucoVista son propios del proyecto y se distribuyen bajo la misma licencia GPL-3.0-or-later.
