#!/bin/bash
# Compila las dos variantes del firmware con arduino-cli y genera los .bin unidos para 0x0.
#   cyd     -> pantalla ILI9341 (la más común)
#   cyd2usb -> variante con 2 puertos USB (ST7789)
set -euo pipefail
cd "$(dirname "$0")"
HERE=$(pwd)
TOOLS=${TOOLS:-/home/claude/tools}
export ARDUINO_DIRECTORIES_DATA=${ARDUINO_DIRECTORIES_DATA:-$TOOLS/arduino15}
export ARDUINO_DIRECTORIES_USER=${ARDUINO_DIRECTORIES_USER:-$TOOLS/ArduinoUser}
CLI=${CLI:-$TOOLS/arduino-cli}
CORE=$ARDUINO_DIRECTORIES_DATA/packages/esp32/hardware/esp32/2.0.17
ESPTOOL=$(find "$ARDUINO_DIRECTORIES_DATA/packages/esp32/tools/esptool_py" -name esptool.py | head -1)
COMMON="-DUSER_SETUP_LOADED=1 -DTFT_WIDTH=240 -DTFT_HEIGHT=320 -DUSE_HSPI_PORT=1 -DTFT_MISO=12 -DTFT_MOSI=13 -DTFT_SCLK=14 -DTFT_CS=15 -DTFT_DC=2 -DTFT_RST=-1 -DLOAD_GLCD=1 -DLOAD_FONT2=1 -DLOAD_FONT4=1 -DSMOOTH_FONT=1 -DSPI_READ_FREQUENCY=20000000 -DSPI_TOUCH_FREQUENCY=2500000"
SK=$(mktemp -d /tmp/gv-esp.XXXXXX)
trap 'rm -rf "$SK"' EXIT
# arduino-cli exige que la carpeta se llame como el .ino
mkdir -p "$SK/glucovista-cyd"
cp glucovista-cyd.ino cert_bundle.h "$SK/glucovista-cyd/"
mkdir -p bin

compilar() {
  local VAR=$1 FLAGS=$2
  local B="$SK/build-$VAR"
  echo "== Compilando $VAR"
  "$CLI" compile --fqbn esp32:esp32:esp32:PartitionScheme=min_spiffs \
    --build-path "$B" \
    --build-property "runtime.tools.ctags.path=$TOOLS/fakectags" \
    --build-property "compiler.cpp.extra_flags=$COMMON $FLAGS" \
    --build-property "compiler.c.extra_flags=$COMMON $FLAGS" \
    "$SK/glucovista-cyd"
  python3 "$ESPTOOL" --chip esp32 merge_bin -o "bin/glucovista-$VAR.bin" \
    --flash_mode dio --flash_freq 40m --flash_size 4MB \
    0x1000 "$B/glucovista-cyd.ino.bootloader.bin" \
    0x8000 "$B/glucovista-cyd.ino.partitions.bin" \
    0xe000 "$CORE/tools/partitions/boot_app0.bin" \
    0x10000 "$B/glucovista-cyd.ino.bin" >/dev/null
  echo "   -> bin/glucovista-$VAR.bin ($(stat -c %s "bin/glucovista-$VAR.bin") bytes)"
}

compilar cyd "-DILI9341_2_DRIVER=1 -DSPI_FREQUENCY=55000000"
compilar cyd2usb "-DST7789_DRIVER=1 -DSPI_FREQUENCY=40000000"
