"""
Capturas del README (manual/img) con datos DEMO simulados y el diseño por defecto (Brisa noche).

No regenera las fotos de la ventana flotante sobre el inicio de un TV real (tv-ventana-flotante-*).
Uso (con la fuente Roboto instalada, como en las capturas): python tests/ui/readme.py [carpeta]   (por defecto escribe en manual/img)
"""
import json
import os
import pathlib
import re
import sys

from playwright.sync_api import sync_playwright

RAIZ = pathlib.Path(__file__).resolve().parents[2]
WEB = (RAIZ / "web" / "index.html").as_uri()
MOCK = RAIZ / "tests" / "ui" / "mock-bridge.js"
SALIDA = pathlib.Path(sys.argv[1]) if len(sys.argv) > 1 else RAIZ / "manual" / "img"
SALIDA.mkdir(parents=True, exist_ok=True)

VERSION_UI = re.search(r"var VERSION = '([^']+)'", (RAIZ / "web" / "app.js").read_text(encoding="utf-8")).group(1)
UI = {"avisoAceptado": "2.4.1", "novedadesVistas": VERSION_UI, "pistaGestos": "1"}
NOMBRE = "Abuela Rosa"   # persona ficticia
# Brisa noche: lo que trae una instalación nueva
DEMO = {"source": "demo", "patientName": NOMBRE, "demoScenario": "rango", "style": "brisa", "appearanceMode": "oscuro"}
EXTRA = {"sensorHace": 3.4 * 86400, "reservoir": 86, "pumpBattery": 62, "bombaHace": 120}
TV = {"viewport": {"width": 960, "height": 540}, "device_scale_factor": 2}
TEL = {"viewport": {"width": 390, "height": 844}, "device_scale_factor": 2, "is_mobile": True, "has_touch": True}
PLAT_TEL = {"isTv": False, "pip": True, "miniMode": "pip", "notifSupported": True}
RELOJ = "2026-03-14T08:20:00-03:00"   # de mañana: «Cómo fue la noche» muestra la noche completa

errores = []


def pagina(nav, contexto, mock, nombre):
    ctx = nav.new_context(**contexto)
    pg = ctx.new_page()
    pg.clock.install(time=RELOJ)
    pg.clock.resume()
    pg.on("pageerror", lambda e: errores.append(f"{nombre}: {e}"))
    pg.add_init_script(script="window.__GV_MOCK = " + json.dumps(mock) + ";")
    pg.add_init_script(path=str(MOCK))
    pg.goto(WEB)
    pg.wait_for_timeout(900)
    return ctx, pg


def foto(pg, nombre):
    pg.wait_for_timeout(700)
    pg.screenshot(path=str(SALIDA / f"{nombre}.png"))
    print("captura", nombre)


def main():
    with sync_playwright() as p:
        nav = p.chromium.launch(executable_path=os.environ.get("GV_CHROME", "/usr/bin/google-chrome") or None, args=["--no-sandbox"])
        tel = {"config": DEMO, "ui": UI, "plat": PLAT_TEL, "extra": EXTRA, "historial": "encendido"}
        tv = {"config": DEMO, "ui": UI, "extra": EXTRA, "historial": "encendido"}

        ctx, pg = pagina(nav, TV, tv, "tv")
        foto(pg, "tv")
        pg.keyboard.press("ArrowDown")
        pg.keyboard.press("ArrowRight")
        pg.keyboard.press("ArrowRight")
        foto(pg, "tv-pestanas")
        ctx.close()

        alerta = {"activa": "ub", "nombre": "Urgente baja", "mensaje": "Urgente baja: 49 mg/dL ↓", "color": "ub", "repiteMin": 5}
        ctx, pg = pagina(nav, TV, dict(tv, config=dict(DEMO, demoScenario="urgbaja"), alerta=alerta), "alerta")
        foto(pg, "alerta")
        ctx.close()
        ctx, pg = pagina(nav, TV, dict(tv, config=dict(DEMO, demoScenario="alta")), "alta")
        foto(pg, "alta")
        ctx.close()

        ctx, pg = pagina(nav, TEL, tel, "telefono")
        foto(pg, "telefono")
        pg.evaluate("window.__famExtra = [{ nombre: 'Tomás' }]")   # una segunda persona (ficticia) en Familia
        for accion, nombre in [("dia", "vista-dia"), ("noche", "vista-noche"), ("sensor", "vista-sensor"), ("familia", "vista-familia")]:
            pg.evaluate("GV.openMenu()")
            pg.wait_for_timeout(300)
            pg.click(f'[data-accion="{accion}"]')
            pg.wait_for_timeout(1200 if accion == "familia" else 400)
            foto(pg, nombre)
            pg.evaluate("while (GV.back()) {}")   # la vista y el menú del que salió
            pg.wait_for_timeout(400)
        pg.click("#btnVelador")
        foto(pg, "vista-velador")
        ctx.close()
        nav.close()
    for e in errores:
        print("ERROR JS:", e)
    sys.exit(1 if errores else 0)


if __name__ == "__main__":
    main()
