"""
Prueba la interfaz como la ve la app de iPhone: sin window.GlucoVistaAndroid, con window.GlucoVistaIOS
y el puente por prompt("gv:{…}") de web/datos.js. El «código nativo» es el puente simulado de
mock-bridge.js, atendido desde un prompt() de JavaScript (como lo hace WKUIDelegate en la app).

Uso: python tests/ui/iphone.py [carpeta de capturas]
"""
import json
import os
import pathlib
import sys

from playwright.sync_api import sync_playwright

RAIZ = pathlib.Path(__file__).resolve().parents[2]
WEB = (RAIZ / "web" / "index.html").as_uri()
MOCK = RAIZ / "tests" / "ui" / "mock-bridge.js"
SALIDA = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else RAIZ.parent / "out" / "iphone")
SALIDA.mkdir(parents=True, exist_ok=True)
IPHONE = {"viewport": {"width": 390, "height": 844}, "device_scale_factor": 3, "is_mobile": True, "has_touch": True}

# Lo que hace la app: marca window.GlucoVistaIOS y atiende prompt("gv:…") con el código nativo.
PUENTE_IOS = """
(function () {
  var nativo = window.GlucoVistaAndroid;
  delete window.GlucoVistaAndroid;
  window.GlucoVistaIOS = true;
  window.__llamadasIos = [];
  var base = nativo.getPlatform;
  nativo.getPlatform = function () {
    var p = JSON.parse(base());
    p.platform = 'ios'; p.isTv = false; p.canExit = false; p.notifSupported = false; p.alerts = false; p.floating = false; p.miniMode = 'ninguno';
    return JSON.stringify(p);
  };
  window.prompt = function (t) {
    if (String(t).indexOf('gv:') !== 0) return null;
    var o = JSON.parse(String(t).slice(3));
    window.__llamadasIos.push(o.m);
    if (typeof nativo[o.m] !== 'function') return null;
    var r = nativo[o.m].apply(nativo, o.a);
    return r === undefined || r === null ? null : String(r);
  };
})();
"""

problemas = []
errores = []


def verificar(cond, msg):
    if not cond:
        problemas.append(msg)
        print("PROBLEMA:", msg)


def pagina(nav, mock, nombre):
    ctx = nav.new_context(**IPHONE)
    pg = ctx.new_page()
    pg.on("pageerror", lambda e: errores.append(f"{nombre}: {e}"))
    pg.add_init_script(script="window.__GV_MOCK = " + json.dumps(mock) + ";")
    pg.add_init_script(path=str(MOCK))
    pg.add_init_script(script=PUENTE_IOS)
    pg.goto(WEB)
    pg.wait_for_timeout(900)
    return ctx, pg


def main():
    chrome = os.environ.get("GV_CHROME")
    with sync_playwright() as p:
        nav = p.chromium.launch(executable_path=chrome) if chrome else p.chromium.launch()
        version = __import__("re").search(r"var VERSION = '([^']+)'", (RAIZ / "web" / "app.js").read_text(encoding="utf-8")).group(1)
        ui = {"avisoAceptado": "2.4.1", "novedadesVistas": version}

        # Instalación nueva: aviso y asistente, por el puente de iPhone
        ctx, pg = pagina(nav, {"config": {}, "ui": {}}, "nueva")
        verificar(pg.evaluate("datos.tipo") == "ios", "datos.js no eligió el puente de iPhone")
        verificar(pg.is_visible("#dlgAviso"), "instalación nueva: falta el aviso")
        pg.screenshot(path=str(SALIDA / "01-aviso.png"))
        ctx.close()

        # Configurada: lectura, menú sin lo que no existe en iPhone
        ctx, pg = pagina(nav, {"config": {"source": "demo", "patientName": "Trini", "style": "brisa"}, "ui": ui}, "principal")
        pg.wait_for_timeout(600)
        verificar("requestReading" in pg.evaluate("window.__llamadasIos"), "no pidió la lectura por el puente")
        verificar(pg.inner_text("#valor").strip() not in ("", "---"), "no muestra el valor")
        pg.screenshot(path=str(SALIDA / "02-principal.png"))
        pg.evaluate("GV.openMenu()")
        pg.wait_for_timeout(400)
        for item, nombre in (("itemAlertas", "Alertas"), ("itemAct", "Actualizaciones"), ("itemSalir", "Salir"), ("itemMini", "Miniatura"), ("itemNotif", "Notificación")):
            verificar(pg.evaluate(f"document.getElementById('{item}').hidden"), f"menú de iPhone muestra {nombre}")
        verificar(not pg.evaluate("document.querySelector('[data-accion=\"historial\"]').hidden"), "menú de iPhone sin Historial guardado")
        pg.screenshot(path=str(SALIDA / "03-menu.png"))
        pg.click('[data-accion="apariencia"]')
        pg.wait_for_timeout(400)
        verificar(pg.evaluate("document.getElementById('apVentana').hidden"), "Apariencia muestra la ventana flotante")
        pg.screenshot(path=str(SALIDA / "04-apariencia.png"))
        pg.evaluate("GV.back()")
        pg.wait_for_timeout(300)
        pg.evaluate("GV.openMenu()")
        pg.wait_for_timeout(300)
        pg.click('[data-accion="ajustes"]')
        pg.wait_for_timeout(400)
        verificar(pg.evaluate("document.getElementById('ajBoot').hidden && document.getElementById('ajAct').hidden"), "Ajustes muestra opciones de Android")
        verificar(pg.evaluate("document.getElementById('ajAlertas').hidden"), "Ajustes deja abrir Alertas en iPhone (no suenan)")
        pg.fill("#ajNombre", "Trinidad")
        pg.click("#btnGuardar")
        pg.wait_for_timeout(600)
        verificar("saveConfig" in pg.evaluate("window.__llamadasIos"), "Guardar no pasó por el puente")
        verificar(pg.evaluate("datos.leerConfig().patientName") == "Trinidad", "el nombre no quedó guardado")
        pg.screenshot(path=str(SALIDA / "05-ajustes.png"))
        ctx.close()

        # Modo automático: sigue al modo oscuro del iPhone aunque la hora diga «claro»
        ctx, pg = pagina(nav, {"config": {"source": "demo", "appearanceMode": "auto", "lightFrom": "00:00", "lightTo": "23:59"},
                               "plat": {"systemDark": True, "sdk": 17}, "ui": ui}, "auto")
        verificar(not pg.evaluate("document.body.classList.contains('claro')"),
                  "modo automático no siguió el modo oscuro del iPhone")
        ctx.close()

        # Familia (asíncrona por el puente)
        ctx, pg = pagina(nav, {"config": {"source": "ns", "nsUrl": "https://x.example", "style": "brisa"}, "ui": ui}, "familia")
        pg.evaluate("GV.openMenu()")
        pg.wait_for_timeout(300)
        pg.click('[data-accion="familia"]')
        pg.wait_for_timeout(900)
        verificar(pg.evaluate("document.querySelectorAll('.f-card').length") >= 1, "Familia vacía por el puente de iPhone")
        pg.screenshot(path=str(SALIDA / "06-familia.png"))
        ctx.close()
        nav.close()

    print(f"capturas en {SALIDA}; {len(problemas)} problemas; {len(errores)} errores JS")
    for e in errores:
        print("ERROR JS:", e)
    sys.exit(1 if problemas or errores else 0)


if __name__ == "__main__":
    main()
