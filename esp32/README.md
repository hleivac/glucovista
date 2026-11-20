# GlucoVista para ESP32 «Cheap Yellow Display» (ESP32-2432S028R)

Firmware de pantalla de velador: lee LibreLinkUp o Nightscout por WiFi y muestra el valor gigante, la flecha de tendencia y la antigüedad. Instrucciones de compra, grabado y configuración: ver el [README principal](../README.md#esp32-cheap-yellow-display).

> Herramienta secundaria de visualización. **No es un dispositivo médico**; no tomes decisiones de tratamiento ni de dosis con ella.

## Archivos

| Archivo | Qué es |
|---|---|
| `glucovista-cyd.ino` | Firmware completo (pantalla, portal WiFi, modo noche y red) |
| `cert_bundle.h` | Certificados raíz (formato `esp_crt_bundle`) para validar HTTPS |
| `platformio.ini` | Compilación alternativa con PlatformIO (`pio run -e cyd` / `-e cyd2usb`) |
| `build.sh` | Compilación con arduino-cli y generación de los `.bin` unidos |
| `bin/glucovista-cyd.bin` | Variante ILI9341 (un puerto USB), para grabar en `0x0` |
| `bin/glucovista-cyd2usb.bin` | Variante ST7789 (dos puertos USB), para grabar en `0x0` |
| `tests/extraer_y_probar.sh` | Prueba en el host (g++) el bloque `PURAS` del firmware: fechas, antigüedad, validaciones del portal, red local, selección de Nightscout, clave del portal y flechas |

## Red (sección `RED` del firmware)

- **Tarea de red aparte** (`gv-red`, FreeRTOS en el núcleo 0): la consulta no bloquea la pantalla. La tarea principal redibuja cada minuto y en el segundo en que la lectura deja de estar vigente, así que el valor pasa a «Sin datos recientes» a tiempo aunque una consulta quede colgada.
- **Plazos**: 25 s en total por consulta (con `millis()`, revisado antes de cada petición y mientras se lee el JSON), 10 s por conexión, por lectura y por *handshake* TLS (`setHandshakeTimeout`; por defecto serían 120 s). Sin redirecciones HTTP.
- **HTTPS validado** con `WiFiClientSecure::setCACertBundle(x509_crt_bundle)`; no se desactiva la verificación de certificados. Nightscout por `http://` solo con conexión sin cifrar explícita, y **el token solo se envía por `http://` a la red local** (192.168.x.x, 10.x.x.x, 172.16–31.x.x, 169.254.x.x, `.local`, nombres sin dominio, IPv6 ULA/enlace local).
- **LibreLinkUp**: `POST /llu/auth/login` con las cabeceras de la app de seguidores (`product: llu.android`, `version` desde 4.16.0). Sigue la redirección regional solo si la región cumple `^[a-z0-9]{2,5}$` (el servidor queda siempre en `*.libreview.io`), repite con `data.minimumVersion` solo si cumple `^[0-9][0-9.]{0,15}$` y la guarda, avisa si hay que aceptar términos (`status 4`) y limita los reintentos a 4. `Authorization: Bearer` y `Account-Id` (SHA-256 de `data.user.id`). La sesión se reutiliza hasta que vence (5 min de margen) o el servidor responde 401/403; entonces vuelve a ingresar una vez.
- Lectura desde `GET /llu/connections`: primer paciente con `glucoseMeasurement`; `ValueInMgPerDl` (o `Value` × 18,0182 si es < 35, en mmol/L), aceptado solo si es un número entre 10 y 700 (NaN o texto se rechazan); `TrendArrow` 1..5 → −2..2. Hora: `FactoryTimestamp` (UTC) manda; si también viene `Timestamp`, la diferencia debe ser un desfase horario posible (−12..+14 h en múltiplos de 15 min) o la lectura se descarta; `Timestamp` (zona configurada) solo si falta `FactoryTimestamp` y nunca si queda en el futuro.
- **Nightscout**: `GET /api/v1/entries/sgv.json?count=10` (+ `&token=` codificado para URL); se elige la entrada **más nueva con valor válido y fecha no más de 10 min en el futuro**, así una entrada mal fechada no tapa a las reales.
- **Antigüedad**: minutos con piso (sin redondear). Una lectura más de 10 min en el futuro se considera vieja; vigente si no supera los minutos configurados, al segundo (igual que la app).
- Fechas: se rechazan días inexistentes (31/02) y el cálculo usa 64 bits (sin desborde en 2038).
- Si la hora de una lectura no se puede leer, la consulta falla con «Hora de lectura ilegible» y se conserva la última lectura válida, que pasará a «sin datos» cuando quede vieja: nunca se supone «ahora».
- JSON con ArduinoJson 7, filtros y límite de anidamiento, leyendo el flujo HTTP/1.0 directamente (poca memoria).

## Portal de configuración

- La red `GlucoVista-XXXX` usa una **clave aleatoria de 10 caracteres propia de cada placa**, generada con el generador de hardware al primer arranque, guardada en la memoria de la placa y **mostrada en la pantalla** del portal. Ya no existe una clave fija.
- Las claves (WiFi, LibreLinkUp y token de Nightscout) no se muestran: los campos son de contraseña con «(sin cambios)».
- Antes de guardar se valida todo y, si algo falla, no se guarda nada: fuente, región y zona horaria de listas blancas; dirección de Nightscout normalizada y válida; rangos enteros con `urgente baja < baja < alta < urgente alta` (un campo vacío ya no pasa al mínimo); minutos de dato viejo entre 1 y 60.
- Si cambia el destino (correo o región de LibreLinkUp, dirección de Nightscout o red WiFi), el secreto anterior no se reutiliza: hay que escribirlo de nuevo (o marcar «Borrar el token guardado»).
- **Borrar todo**: borra la NVS completa (incluida la WiFi que guarda el sistema) y reinicia con una clave de portal nueva.
- **Riesgo conocido**: la placa no usa cifrado de flash ni Secure Boot, así que alguien con la placa en la mano puede leer la NVS (WiFi y clave de LibreLinkUp) con `esptool read_flash`. Usa una cuenta seguidora exclusiva y «Borrar todo» antes de regalar o desechar la placa.

## Pitidos (opcional)

Apagados por defecto; se activan en el portal. Con un parlante en el conector **SPEAK** (GPIO 26, canal LEDC 2, distinto del de la luz de fondo): tres pitidos agudos tras cada consulta con **urgente baja vigente y válida**, y un pitido largo como máximo cada 5 min cuando no hay datos recientes. Una lectura vieja, inválida o futura nunca pita como urgente baja. Son un complemento: no reemplazan las alarmas del sensor ni de la app oficial.

## Comportamiento conocido

- Tras 30 min sin ninguna lectura correcta la placa se reinicia (falla hacia el lado seguro: al volver muestra «sin datos» hasta tener una lectura nueva; la última lectura vivía solo en RAM).

## Compilar

```bash
./build.sh
```

Requiere arduino-cli con el núcleo ESP32 2.0.17 y las librerías TFT_eSPI 2.5.43, ArduinoJson 7.4.2 y XPT2046_Touchscreen (rutas configurables con `TOOLS`, `ARDUINO_DIRECTORIES_DATA` y `ARDUINO_DIRECTORIES_USER`). Esquema de particiones `min_spiffs`. El `.bin` unido contiene bootloader (`0x1000`), particiones (`0x8000`), `boot_app0` (`0xe000`) y la aplicación (`0x10000`), y se graba completo en `0x0`.
