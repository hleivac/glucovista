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
| `tests/extraer_y_probar.sh` | Prueba en el host las funciones de fechas y flechas |

## Red (sección `RED` del firmware)

- **HTTPS validado** con `WiFiClientSecure::setCACertBundle(x509_crt_bundle)`; no se desactiva la verificación de certificados. Para Nightscout en la red local con `http://` explícito se usa una conexión sin cifrar.
- **LibreLinkUp**: `POST /llu/auth/login` con las cabeceras de la app de seguidores (`product: llu.android`, `version` desde 4.16.0). Sigue la redirección regional (`data.redirect` + `data.region`), repite con `data.minimumVersion` y la guarda en la memoria de la placa, avisa si hay que aceptar términos (`status 4`) y limita los reintentos a 4. Las consultas llevan `Authorization: Bearer` y `Account-Id` (SHA-256 en hexadecimal de `data.user.id`). La sesión se reutiliza hasta que vence (con 5 min de margen) o el servidor responde 401/403; entonces vuelve a ingresar una vez.
- Lectura desde `GET /llu/connections`: primer paciente con `glucoseMeasurement`; `ValueInMgPerDl` (o `Value` × 18,0182 si es < 35, en mmol/L); `TrendArrow` 1..5 → −2..2; hora desde `FactoryTimestamp` (UTC), con `Timestamp` (hora local según la zona configurada) como respaldo.
- **Nightscout**: `GET /api/v1/entries/sgv.json?count=1` (+ `&token=` codificado para URL); acepta la dirección con o sin `https://` y con o sin `/` final; `direction` → −3..3.
- Si la hora de una lectura no se puede leer, la consulta falla con «Hora de lectura ilegible» y se conserva la última lectura válida, que pasará a «sin datos» cuando quede vieja: nunca se supone «ahora».
- En error: mensaje corto en `rd.error` sin tocar el valor anterior.
- JSON con ArduinoJson 7 y filtros, leyendo el flujo HTTP/1.0 directamente (poca memoria).

## Compilar

```bash
./build.sh
```

Requiere arduino-cli con el núcleo ESP32 2.0.17 y las librerías TFT_eSPI 2.5.43, ArduinoJson 7.4.2 y XPT2046_Touchscreen (rutas configurables con `TOOLS`, `ARDUINO_DIRECTORIES_DATA` y `ARDUINO_DIRECTORIES_USER`). Esquema de particiones `min_spiffs`. El `.bin` unido contiene bootloader (`0x1000`), particiones (`0x8000`), `boot_app0` (`0xe000`) y la aplicación (`0x10000`), y se graba completo en `0x0`.
