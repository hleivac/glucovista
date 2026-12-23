"""
Imagen de perfil (avatar).

Teléfono: sin imagen elegida la pantalla principal no cambia; desde el menú se elige un dibujo, que
aparece antes del nombre y se cambia tocándolo; «Ninguna» lo quita. En Familia cada persona tiene su
avatar (o sus iniciales) y el botón «Imágenes» elige el de cualquiera de ellas. Lo guardado no
contiene los nombres en claro.
TV: el selector se recorre con las flechas y OK guarda.

Uso: python tests/ui/avatares.py [carpeta de capturas]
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
SALIDA = pathlib.Path(sys.argv[1]) if len(sys.argv) > 1 else pathlib.Path("/tmp/gv-avatares")
SALIDA.mkdir(parents=True, exist_ok=True)

VERSION_UI = re.search(r"var VERSION = '([^']+)'", (RAIZ / "web" / "app.js").read_text(encoding="utf-8")).group(1)
UI = {"avisoAceptado": "2.4.1", "novedadesVistas": VERSION_UI, "pistaGestos": "1"}
DEMO = {"source": "demo", "patientName": "Abuela Rosa", "demoScenario": "rango", "style": "brisa", "appearanceMode": "oscuro"}
TEL = {"viewport": {"width": 390, "height": 844}, "device_scale_factor": 2, "is_mobile": True, "has_touch": True}
TV = {"viewport": {"width": 960, "height": 540}, "device_scale_factor": 2}

problemas, errores = [], []


def verificar(cond, msg):
    if not cond:
        problemas.append(msg)
        print("PROBLEMA:", msg)


def pagina(nav, contexto, mock, nombre):
    ctx = nav.new_context(**contexto)
    pg = ctx.new_page()
    pg.on("pageerror", lambda e: errores.append(f"{nombre}: {e}"))
    pg.add_init_script(script="window.__GV_MOCK = " + json.dumps(mock) + ";")
    pg.add_init_script(path=str(MOCK))
    pg.goto(WEB)
    pg.wait_for_timeout(900)
    return ctx, pg


def guardado(pg):
    return pg.evaluate("GlucoVistaAndroid.uiGet('avatares')") or ""


def telefono(nav):
    ctx, pg = pagina(nav, TEL, {"config": DEMO, "ui": UI, "plat": {"isTv": False}}, "telefono")
    verificar(not pg.is_visible("#btnAvatar"), "teléfono: sin imagen elegida ya se ve un avatar")

    pg.evaluate("GV.openMenu()")
    pg.wait_for_timeout(300)
    pg.click('[data-accion="avatar"]')
    pg.wait_for_timeout(400)
    verificar(pg.is_visible("#dlgAvatar"), "teléfono: el menú no abre el selector")
    verificar(pg.locator("#avGrid .av-op").count() == 22, f"teléfono: el selector tiene {pg.locator('#avGrid .av-op').count()} opciones (esperado 22)")
    verificar("Abuela Rosa" in pg.inner_text("#tAvatar"), "teléfono: el título no nombra a la persona")
    pg.screenshot(path=str(SALIDA / "a1-selector.png"))
    pg.click('#avGrid [data-av="montana"]')
    pg.wait_for_timeout(500)
    verificar(pg.is_hidden("#dlgAvatar"), "teléfono: elegir no cierra el selector")
    verificar(pg.is_visible("#btnAvatar"), "teléfono: el avatar no aparece antes del nombre")
    verificar(pg.locator('#btnAvatar use[*|href="#av-montana"]').count() == 1, "teléfono: no se ve la montaña")
    g = guardado(pg)
    verificar("montana" in g and "Rosa" not in g and "rosa" not in g, f"teléfono: lo guardado tiene el nombre en claro o no tiene la imagen: {g}")
    pg.screenshot(path=str(SALIDA / "a2-principal.png"))

    pg.click("#btnAvatar")
    pg.wait_for_timeout(400)
    verificar(pg.is_visible("#dlgAvatar"), "teléfono: tocar el avatar no abre el selector")
    verificar(pg.get_attribute('#avGrid [data-av="montana"]', "aria-pressed") == "true", "teléfono: el selector no marca la imagen actual")
    pg.click('#avGrid [data-av=""]')
    pg.wait_for_timeout(400)
    verificar(not pg.is_visible("#btnAvatar"), "teléfono: «Ninguna» no quita el avatar")

    # Familia: iniciales por defecto; «Imágenes» elige para otra persona
    pg.evaluate("window.__famExtra = [{ nombre: 'Tomás' }]")
    pg.evaluate("GV.openMenu()")
    pg.wait_for_timeout(300)
    pg.click('[data-accion="familia"]')
    pg.wait_for_timeout(1200)
    verificar(pg.locator("#famLista .f-av").count() >= 2, "familia: las tarjetas no tienen avatar")
    verificar(pg.locator("#famLista .avatar-ini").count() >= 2, "familia: sin imagen elegida no se ven las iniciales")
    pg.click("#btnFamImagenes")
    pg.wait_for_timeout(400)
    verificar(pg.is_visible("#avPersonas"), "familia: el selector no deja elegir la persona")
    boton = pg.locator("#avPersonas .seg", has_text="Tomás")
    verificar(boton.count() == 1, "familia: Tomás no está entre las personas")
    if boton.count():
        boton.click()
        pg.wait_for_timeout(200)
        verificar("Tomás" in pg.inner_text("#tAvatar"), "familia: elegir la persona no cambia el título")
        pg.click('#avGrid [data-av="dino"]')
        pg.wait_for_timeout(600)
        verificar(pg.is_hidden("#dlgAvatar") and pg.is_visible("#dlgFamilia"), "familia: después de elegir no vuelve a Familia")
        verificar(pg.locator('#famLista use[*|href="#av-dino"]').count() == 1, "familia: la tarjeta de Tomás no muestra el dinosaurio")
        verificar(not pg.is_visible("#btnAvatar"), "familia: elegir para Tomás cambió la pantalla principal")
    pg.screenshot(path=str(SALIDA / "a3-familia.png"))
    ctx.close()


def tv(nav):
    ctx, pg = pagina(nav, TV, {"config": DEMO, "ui": UI}, "tv")
    pg.evaluate("GV.openMenu()")
    pg.wait_for_timeout(300)
    pg.click('[data-accion="avatar"]')
    pg.wait_for_timeout(400)
    foco = lambda: pg.evaluate("document.activeElement && document.activeElement.getAttribute('data-av')")
    verificar(foco() == "pino", f"TV: el foco empieza en {foco()} (esperado la primera imagen)")
    pg.keyboard.press("ArrowRight")
    pg.keyboard.press("ArrowRight")
    verificar(foco() == "ola", f"TV: con ▶▶ el foco está en {foco()} (esperado ola)")
    pg.screenshot(path=str(SALIDA / "a4-tv-selector.png"))
    pg.keyboard.press("Enter")
    pg.wait_for_timeout(500)
    verificar(pg.is_visible("#btnAvatar") and pg.locator('#btnAvatar use[*|href="#av-ola"]').count() == 1, "TV: OK no guardó la imagen")
    pg.screenshot(path=str(SALIDA / "a5-tv-principal.png"))
    ctx.close()


def main():
    with sync_playwright() as p:
        nav = p.chromium.launch(executable_path=os.environ.get("GV_CHROME", "/usr/bin/google-chrome") or None, args=["--no-sandbox"])
        telefono(nav)
        tv(nav)
        nav.close()
    for e in errores:
        print("ERROR JS:", e)
    print(f"capturas en {SALIDA}; {len(problemas)} problemas; {len(errores)} errores JS")
    sys.exit(1 if problemas or errores else 0)


if __name__ == "__main__":
    main()
