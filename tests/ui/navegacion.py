"""
Navegación sin menú (2.6).

Teléfono: deslizar a la derecha abre «Cómo fue la noche», a la izquierda el resumen del día y hacia
arriba la familia; el gesto contrario las cierra; hacia abajo pide una lectura nueva; un gesto corto vuelve a su lugar; los bordes se
ignoran. La lámpara abre el velador y el chip del sensor abre «Sensor y bomba».
TV: ▼ abre las pestañas, ◀ ▶ eligen, OK abre la vista, Atrás vuelve a la pestaña y ▲ las oculta.

Uso: python tests/ui/navegacion.py [carpeta de capturas]
"""
import json
import pathlib
import os
import sys

from playwright.sync_api import sync_playwright

RAIZ = pathlib.Path(__file__).resolve().parents[2]
WEB = (RAIZ / "web" / "index.html").as_uri()
MOCK = RAIZ / "tests" / "ui" / "mock-bridge.js"
SALIDA = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else RAIZ.parent / "out" / "navegacion")
SALIDA.mkdir(parents=True, exist_ok=True)

import re
VERSION_UI = re.search(r"var VERSION = '([^']+)'", (RAIZ / "web" / "app.js").read_text(encoding="utf-8")).group(1)
ACEPTADO = {"avisoAceptado": "2.4.1", "novedadesVistas": VERSION_UI, "pistaGestos": "1"}
DEMO = {"source": "demo", "patientName": "Trini", "demoScenario": "rango"}
TEL = {"viewport": {"width": 390, "height": 844}, "device_scale_factor": 2, "is_mobile": True, "has_touch": True}
TV = {"viewport": {"width": 960, "height": 540}, "device_scale_factor": 2}
PLAT_TEL = {"isTv": False, "pip": True, "miniMode": "pip", "notifSupported": True}

# Desliza con eventos táctiles reales (Touch + TouchEvent), en pasos, como un dedo.
DESLIZAR = """([x0, y0, x1, y1, pasos, ms]) => new Promise(listo => {
  const el0 = document.elementFromPoint(x0, y0);
  const toque = (x, y) => new Touch({ identifier: 1, target: el0, clientX: x, clientY: y });
  const lanzar = (tipo, x, y) => {
    const t = tipo === 'touchend' ? [] : [toque(x, y)];
    el0.dispatchEvent(new TouchEvent(tipo, { bubbles: true, cancelable: true, touches: t, targetTouches: t, changedTouches: [toque(x, y)] }));
  };
  lanzar('touchstart', x0, y0);
  let i = 0;
  const paso = () => {
    i++;
    const x = x0 + (x1 - x0) * i / pasos, y = y0 + (y1 - y0) * i / pasos;
    lanzar('touchmove', x, y);
    if (i < pasos) setTimeout(paso, ms); else { lanzar('touchend', x, y); listo(); }
  };
  setTimeout(paso, ms);
})"""

problemas = []
errores = []


def verificar(cond, msg):
    if not cond:
        problemas.append(msg)
        print("PROBLEMA:", msg)


def pagina(nav, contexto, mock, nombre):
    ctx = nav.new_context(**contexto)
    pg = ctx.new_page()
    pg.on("pageerror", lambda e: errores.append(f"{nombre}: {e}"))
    pg.on("console", lambda m: m.type == "error" and errores.append(f"{nombre} consola: {m.text}"))
    pg.add_init_script(script="window.__GV_MOCK = " + json.dumps(mock) + ";")
    pg.add_init_script(path=str(MOCK))
    pg.goto(WEB)
    pg.wait_for_timeout(600)
    return ctx, pg


def arriba(pg):
    return pg.evaluate("(() => { const l = [...document.querySelectorAll('.capa .dialogo')].filter(d => !d.hidden); return l.length ? l[l.length - 1].id : null; })()")


def deslizar(pg, x0, y0, x1, y1, pasos=12, ms=16):
    pg.evaluate(DESLIZAR, [x0, y0, x1, y1, pasos, ms])
    pg.wait_for_timeout(450)


def telefono(nav):
    ctx, pg = pagina(nav, TEL, {"config": DEMO, "ui": ACEPTADO, "plat": PLAT_TEL, "extra": {"sensorHace": 3.4 * 86400}}, "telefono")
    verificar(pg.is_visible("#btnVelador"), "teléfono: no se ve la lámpara")
    verificar(pg.is_visible("#pagPuntos"), "teléfono: no se ven los puntos de página")
    verificar(not pg.is_visible("#pestReposo"), "teléfono: se ven las pestañas de la TV")
    pg.screenshot(path=str(SALIDA / "t1-principal.png"))

    # Captura a mitad del gesto: la pantalla cede y asoma la pista
    pg.evaluate("""() => { const v = document.getElementById('vista'), el = document.elementFromPoint(200, 420);
      const t = (x) => new Touch({ identifier: 1, target: el, clientX: x, clientY: 420 });
      el.dispatchEvent(new TouchEvent('touchstart', { bubbles: true, cancelable: true, touches: [t(120)], changedTouches: [t(120)] }));
      for (let x = 130; x <= 230; x += 10) el.dispatchEvent(new TouchEvent('touchmove', { bubbles: true, cancelable: true, touches: [t(x)], changedTouches: [t(x)] }));
      window.__elGesto = el; }""")
    pg.wait_for_timeout(100)
    verificar(pg.is_visible("#gestoPista"), "teléfono: al deslizar no asoma la pista")
    verificar("noche" in pg.inner_text("#gestoTxt").lower(), "teléfono: la pista no dice a dónde lleva")
    pg.screenshot(path=str(SALIDA / "t2-a-mitad.png"))
    pg.evaluate("""() => { const el = window.__elGesto, t = new Touch({ identifier: 1, target: el, clientX: 230, clientY: 420 });
      el.dispatchEvent(new TouchEvent('touchend', { bubbles: true, cancelable: true, touches: [], changedTouches: [t] })); }""")
    pg.wait_for_timeout(500)
    verificar(arriba(pg) == "dlgNoche", f"teléfono: deslizar a la derecha abre {arriba(pg)} (esperado dlgNoche)")
    pg.screenshot(path=str(SALIDA / "t3-noche.png"))
    deslizar(pg, 300, 420, 80, 425)
    verificar(arriba(pg) is None, f"teléfono: deslizar a la izquierda en la noche no vuelve ({arriba(pg)})")
    verificar(pg.evaluate("getComputedStyle(document.querySelector('#vista .contenido')).transform") in ("none", "matrix(1, 0, 0, 1, 0, 0)"),
              "teléfono: la pantalla principal quedó corrida")

    deslizar(pg, 300, 420, 80, 425)
    verificar(arriba(pg) == "dlgDia", f"teléfono: deslizar a la izquierda abre {arriba(pg)} (esperado dlgDia)")
    deslizar(pg, 80, 420, 320, 425)
    verificar(arriba(pg) is None, "teléfono: deslizar a la derecha en el resumen no vuelve")

    deslizar(pg, 195, 650, 200, 330)
    verificar(arriba(pg) == "dlgFamilia", f"teléfono: deslizar hacia arriba abre {arriba(pg)} (esperado dlgFamilia)")
    pg.wait_for_timeout(600)
    pg.screenshot(path=str(SALIDA / "t4-familia.png"))
    deslizar(pg, 195, 300, 200, 700)
    verificar(arriba(pg) is None, f"teléfono: deslizar hacia abajo en familia no vuelve ({arriba(pg)})")

    pg.evaluate("window.__mockLlamadas = []")
    deslizar(pg, 195, 200, 200, 520)
    pg.wait_for_timeout(300)
    verificar(arriba(pg) is None, f"teléfono: deslizar hacia abajo abrió {arriba(pg)}")
    verificar("requestReading:forzada" in pg.evaluate("window.__mockLlamadas"), "teléfono: deslizar hacia abajo no pidió una lectura nueva")
    pg.evaluate("window.__mockLlamadas = []")
    deslizar(pg, 195, 830, 200, 400)          # desde la barra de gestos del sistema: no es nuestro
    verificar(arriba(pg) is None, "teléfono: un gesto desde el borde inferior abrió familia")

    deslizar(pg, 200, 420, 240, 422)          # corto: no abre nada y vuelve a su lugar
    verificar(arriba(pg) is None, "teléfono: un gesto corto abrió una vista")
    deslizar(pg, 10, 420, 300, 422)           # desde el borde: es del sistema
    verificar(arriba(pg) is None, "teléfono: un gesto desde el borde abrió una vista")
    deslizar(pg, 200, 700, 205, 300, pasos=10)    # vertical largo hacia arriba con desvío: Familia, no Noche
    verificar(arriba(pg) == "dlgFamilia", "teléfono: el gesto hacia arriba no abrió familia")
    pg.click("#dlgFamilia .v-x")
    pg.wait_for_timeout(300)

    pg.click("#chipSensor")
    pg.wait_for_timeout(300)
    verificar(arriba(pg) == "dlgSensor", f"teléfono: el chip del sensor abre {arriba(pg)}")
    pg.click("#dlgSensor .v-x")
    pg.wait_for_timeout(300)
    ctx.close()
    # Brisa (el diseño por defecto): los días del sensor van en una tarjeta, no en el chip
    ctx, pg = pagina(nav, TEL, {"config": dict(DEMO, style="brisa"), "ui": ACEPTADO, "plat": PLAT_TEL, "extra": {"sensorHace": 3.4 * 86400}}, "telefono-brisa")
    verificar(pg.is_visible("#tSensor"), "Brisa: no se ve la tarjeta del sensor")
    pg.click("#tSensor")
    pg.wait_for_timeout(300)
    verificar(arriba(pg) == "dlgSensor", f"Brisa: tocar la tarjeta del sensor abre {arriba(pg)}")
    pg.click("#dlgSensor .v-x")
    pg.wait_for_timeout(300)
    pg.click("#btnVelador")
    pg.wait_for_timeout(300)
    verificar(pg.is_visible("#velador"), "teléfono: la lámpara no abre el velador")
    verificar(arriba(pg) is None, "teléfono: la lámpara abrió también el menú")
    ctx.close()


def tv(nav):
    ctx, pg = pagina(nav, TV, {"config": DEMO, "ui": ACEPTADO}, "tv")
    verificar(pg.is_visible("#pestReposo"), "TV: no se ven las pestañas en reposo")
    verificar(not pg.is_visible("#btnVelador"), "TV: se ve la lámpara del teléfono")
    verificar(not pg.is_visible("#pagPuntos"), "TV: se ven los puntos del teléfono")
    pg.screenshot(path=str(SALIDA / "v1-reposo.png"))
    pg.keyboard.press("ArrowDown")
    pg.wait_for_timeout(300)
    verificar(pg.is_visible("#pestanas"), "TV: ▼ no abre las pestañas")
    foco = lambda: pg.evaluate("document.activeElement.getAttribute('data-pest')")
    verificar(foco() == "ahora", f"TV: el foco empieza en {foco()}")
    pg.screenshot(path=str(SALIDA / "v2-abiertas.png"))
    pg.keyboard.press("ArrowRight")
    pg.keyboard.press("ArrowRight")
    verificar(foco() == "noche", f"TV: ▶▶ llega a {foco()}")
    pg.wait_for_timeout(200)
    pg.screenshot(path=str(SALIDA / "v3-noche-elegida.png"))
    pg.keyboard.press("Enter")
    pg.wait_for_timeout(400)
    verificar(arriba(pg) == "dlgNoche", f"TV: OK abre {arriba(pg)}")
    pg.keyboard.press("Escape")
    pg.wait_for_timeout(400)
    verificar(arriba(pg) is None and foco() == "noche", f"TV: Atrás no vuelve a la pestaña (foco {foco()})")
    for _ in range(9):
        pg.keyboard.press("ArrowRight")
    verificar(foco() == "menu", f"TV: ▶ no se detiene en la última pestaña ({foco()})")
    pg.keyboard.press("ArrowUp")
    pg.wait_for_timeout(200)
    verificar(not pg.is_visible("#pestanas"), "TV: ▲ no oculta las pestañas")
    pg.keyboard.press("ArrowDown")
    pg.keyboard.press("Escape")
    verificar(not pg.is_visible("#pestanas"), "TV: Atrás no oculta las pestañas")
    pg.keyboard.press("ArrowDown")
    pg.keyboard.press("ArrowLeft")
    for _ in range(5):
        pg.keyboard.press("ArrowRight")
    verificar(foco() == "velador", f"TV: esperaba Velador y está en {foco()}")
    pg.keyboard.press("Enter")
    pg.wait_for_timeout(300)
    verificar(pg.is_visible("#velador"), "TV: la pestaña Velador no abre el velador")
    pg.keyboard.press("Escape")
    pg.wait_for_timeout(200)
    # Sin tocar el control, la barra vuelve a reposo
    pg.keyboard.press("ArrowDown")
    pg.wait_for_timeout(10400)
    verificar(not pg.is_visible("#pestanas"), "TV: la barra no vuelve sola a reposo")
    ctx.close()


def main():
    with sync_playwright() as p:
        nav = p.chromium.launch(executable_path=os.environ.get("GV_CHROME", "/usr/bin/google-chrome") or None, args=["--no-sandbox"])
        telefono(nav)
        tv(nav)
        nav.close()
    print(f"capturas en {SALIDA}; {len(problemas)} problemas; {len(errores)} errores JS")
    for e in errores:
        print("ERROR JS:", e)
    sys.exit(1 if problemas or errores else 0)


if __name__ == "__main__":
    main()
