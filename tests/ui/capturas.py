#!/usr/bin/env python3
"""Pruebas visuales de la interfaz con Chrome headless + Playwright.

Carga web/index.html con el puente simulado (mock-bridge.js), recorre las pantallas,
guarda capturas PNG y revisa automáticamente que los elementos principales no se
solapen ni se salgan de la ventana.

Uso: python3 tests/ui/capturas.py [carpeta_salida]
"""
import datetime
import json
import re
import os
import pathlib
import sys

from playwright.sync_api import sync_playwright

RAIZ = pathlib.Path(__file__).resolve().parents[2]
WEB = (RAIZ / "web" / "index.html").as_uri()
MOCK = RAIZ / "tests" / "ui" / "mock-bridge.js"
SALIDA = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else RAIZ.parent / "out" / "capturas")
SALIDA.mkdir(parents=True, exist_ok=True)

TV = {"viewport": {"width": 960, "height": 540}, "device_scale_factor": 2}
COMPACTA = {"viewport": {"width": 320, "height": 180}, "device_scale_factor": 2}
TEL = {"viewport": {"width": 412, "height": 870}, "device_scale_factor": 2}

DEMO = {"source": "demo", "patientName": "Abuela Rosa"}
VERSION_UI = re.search(r"var VERSION = '([^']+)'", (RAIZ / "web" / "app.js").read_text(encoding="utf-8")).group(1)
# Aviso aceptado y las novedades de esta versión ya vistas (si no, cada prueba abriría «Lo nuevo»)
ACEPTADO = {"avisoAceptado": "2.4.1", "novedadesVistas": VERSION_UI}

problemas = []
errores_js = []

REVISAR = """() => {
  const sel = ['#paciente','#reloj','#btnMenu','#hero','#rango','#edadChip','#fuente','#problema',
               '.card-gauge','.card-spark'];
  const vis = [];
  for (const s of sel) {
    const e = document.querySelector(s);
    if (!e) continue;
    const st = getComputedStyle(e);
    if (st.display === 'none' || st.visibility === 'hidden' || e.offsetParent === null) continue;
    const r = e.getBoundingClientRect();
    if (r.width < 1 || r.height < 1) continue;
    vis.push({s, e, r});
  }
  const out = [];
  const W = innerWidth, H = innerHeight;
  for (const a of vis) {
    if (a.r.left < -1 || a.r.top < -1 || a.r.right > W + 1 || a.r.bottom > H + 1)
      out.push('fuera de la ventana: ' + a.s + ' ' + JSON.stringify([a.r.left, a.r.top, a.r.right, a.r.bottom].map(Math.round)));
  }
  for (let i = 0; i < vis.length; i++) for (let j = i + 1; j < vis.length; j++) {
    const a = vis[i], b = vis[j];
    if (a.e.contains(b.e) || b.e.contains(a.e)) continue;
    const x = Math.min(a.r.right, b.r.right) - Math.max(a.r.left, b.r.left);
    const y = Math.min(a.r.bottom, b.r.bottom) - Math.max(a.r.top, b.r.top);
    if (x > 2 && y > 2) out.push('solapa: ' + a.s + ' con ' + b.s + ' (' + Math.round(x) + 'x' + Math.round(y) + ')');
  }
  // El número y la flecha deben caber en la tarjeta héroe, y la flecha no debe tocar el número.
  const hero = document.getElementById('hero').getBoundingClientRect();
  const cuerpoHero = ['lectura', 'sub', 'avisoViejo', 'edadCompacta'];
  for (const id of cuerpoHero) {
    const e = document.getElementById(id);
    if (!e || e.offsetParent === null) continue;
    const r = e.getBoundingClientRect();
    if (r.width < 1) continue;
    if (r.left < hero.left - 1 || r.right > hero.right + 1 || r.top < hero.top - 1 || r.bottom > hero.bottom + 1)
      out.push('se sale de la tarjeta héroe: #' + id);
  }
  const f = document.querySelector('#flecha svg'), v = document.getElementById('valor');
  if (f && f.getBoundingClientRect().width > 0) {
    // ancho real de los dígitos (sin el espaciado final de la letra)
    const rg = document.createRange(); rg.selectNodeContents(v);
    const rv = rg.getBoundingClientRect(), rf = f.getBoundingClientRect();
    const fs = parseFloat(getComputedStyle(document.getElementById('lectura')).fontSize);
    const dibujo = rf.left + rf.width * 0.06;   // la flecha empieza en x=-44 del viewBox -50..50
    if (dibujo - rv.right < fs * 0.06) out.push('la flecha queda muy cerca del número: ' + Math.round(dibujo - rv.right) + ' px');
  }
  return out;
}"""


def pagina(nav, contexto, mock, nombre_ctx, reloj=None):
    ctx = nav.new_context(**contexto)
    pg = ctx.new_page()
    if reloj:   # hora fija (las vistas de la noche dependen de la hora del día)
        pg.clock.install(time=reloj)
        pg.clock.resume()
    pg.on("pageerror", lambda e: errores_js.append(f"{nombre_ctx}: {e}"))
    pg.on("console", lambda m: m.type == "error" and errores_js.append(f"{nombre_ctx} consola: {m.text}"))
    pg.add_init_script(script="window.__GV_MOCK = " + json.dumps(mock) + ";")
    pg.add_init_script(path=str(MOCK))
    pg.goto(WEB)
    pg.wait_for_timeout(500)
    return ctx, pg


def renders_ventana(nav):
    """Renders de la ventana flotante (2.3.1) sobre fondos variados: tamaños, rangos, estados, temas."""
    ctx = nav.new_context(viewport={"width": 1340, "height": 900}, device_scale_factor=2)
    pg = ctx.new_page()
    pg.on("pageerror", lambda e: errores_js.append(f"ventana-flotante: {e}"))
    pg.goto((RAIZ / "tests" / "ui" / "ventana-flotante.html").as_uri())
    pg.wait_for_timeout(400)
    vf = pg.evaluate("window.__vf")
    verificar(vf and vf["tiles"] == 36, f"render de la ventana flotante incompleto: {vf}")
    area = vf["areaMediana"] / (200 * 92)
    verificar(0.35 <= area <= 0.62, f"ventana mediana: {area:.0%} del área anterior (objetivo ≈ 50 %)")
    for sec, nombre in [("#s1", "89a-ventana-flotante-tamanos"), ("#s2", "89b-ventana-flotante-fondos"), ("#s3", "89c-ventana-flotante-tv")]:
        pg.locator(sec).screenshot(path=str(SALIDA / f"{nombre}.png"))
        print("captura", nombre)
    ctx.close()


def foto(pg, nombre, revisar=True):
    pg.wait_for_timeout(400)   # deja terminar las animaciones de apertura (M3, 320 ms)
    if revisar:
        for p in pg.evaluate(REVISAR):
            problemas.append(f"{nombre}: {p}")
    pg.screenshot(path=str(SALIDA / f"{nombre}.png"))
    print("captura", nombre)


def estado(pg):
    return pg.evaluate("document.body.getAttribute('data-estado')")


def verificar(cond, msg):
    if not cond:
        problemas.append(msg)


def main():
    with sync_playwright() as p:
        nav = p.chromium.launch(executable_path=os.environ.get("GV_CHROME", "/usr/bin/google-chrome") or None, args=["--no-sandbox"])

        # 1) Primer uso: aviso, asistente y error de conexión
        ctx, pg = pagina(nav, TV, {}, "primer-uso")
        verificar(pg.is_visible("#dlgAviso"), "primer uso: no se ve el aviso")
        foto(pg, "01-primer-uso-aviso", revisar=False)
        pg.keyboard.press("Enter")          # Entiendo y acepto (con el foco del control remoto)
        pg.wait_for_timeout(200)
        verificar(pg.is_visible("#dlgAsistente"), "tras aceptar no aparece el asistente")
        foto(pg, "02-primer-uso-fuente", revisar=False)
        pg.click('#asisFuente [data-fuente="llu"]')
        pg.fill('[data-k="lluEmail"]', "seguidor@correo.cl")
        pg.fill('[data-k="lluPassword"]', "mala")
        pg.click("#btnConectar")
        pg.wait_for_timeout(400)
        verificar("revisa el correo" in pg.inner_text("#asisResultado"), "asistente: no muestra el error de credenciales")
        verificar(pg.evaluate("window.__mockLlamadas.indexOf('saveConfig') < 0"), "asistente guardó pese al error")
        foto(pg, "03-primer-uso-error-conexion", revisar=False)
        pg.fill('[data-k="lluPassword"]', "buena")
        pg.click("#btnConectar")
        pg.wait_for_timeout(300)
        foto(pg, "04-primer-uso-conectado", revisar=False)
        pg.wait_for_timeout(1800)
        verificar(not pg.is_visible("#capa"), "tras conectar no se cierra el asistente")
        verificar(estado(pg) == "ok", f"tras conectar el estado es {estado(pg)}")
        ctx.close()

        # 2) Pantalla principal en cada rango (DEMO, TV 16:9)
        for i, (esc, esperado) in enumerate([("rango", "ok"), ("baja", "b"), ("urgbaja", "ub"), ("alta", "a"), ("urgalta", "ua")]):
            mock = {"config": dict(DEMO, demoScenario=esc), "ui": ACEPTADO}
            ctx, pg = pagina(nav, TV, mock, esc)
            pg.wait_for_timeout(300)
            verificar(estado(pg) == esperado, f"escenario {esc}: estado {estado(pg)} (esperado {esperado})")
            verificar("DEMO" in pg.inner_text("#fuente"), f"escenario {esc}: no dice DEMO")
            verificar(pg.inner_text("#rango").strip() != "", f"escenario {esc}: sin texto de rango")
            foto(pg, f"{10 + i:02d}-principal-{esc}")
            ctx.close()

        # Flecha doble (Nightscout) y tendencia desconocida
        ctx, pg = pagina(nav, TV, {"config": {"source": "ns", "nsUrl": "x"}, "ui": ACEPTADO, "escenario": "alta", "trend": 3}, "doble")
        pg.wait_for_timeout(300)
        verificar(pg.evaluate("document.querySelectorAll('#flecha svg polygon').length") == 2, "flecha doble no se dibuja")
        foto(pg, "15-principal-nightscout-flecha-doble")
        ctx.close()

        # 3) Sin datos recientes, sin datos y error transitorio
        ctx, pg = pagina(nav, TV, {"config": dict(DEMO, demoScenario="sindatos"), "ui": ACEPTADO}, "viejo")
        pg.wait_for_timeout(300)
        verificar(estado(pg) == "viejo", "sindatos: no pasa a viejo")
        verificar("hace 38 min" in pg.inner_text("#avisoViejo"), "sindatos: no indica hace cuánto")
        verificar(not pg.is_visible("#flecha svg"), "sindatos: se ve la flecha")
        foto(pg, "20-sin-datos-recientes")
        ctx.close()

        ctx, pg = pagina(nav, TV, {"config": {"source": "llu", "lluEmail": "a@b.cl", "lluPassword": "x"}, "ui": ACEPTADO, "lectura": "error-sin-datos"}, "vacio")
        pg.wait_for_timeout(300)
        verificar(estado(pg) == "vacio", f"error sin datos: estado {estado(pg)}")
        foto(pg, "21-sin-datos-error-de-red")
        ctx.close()

        ctx, pg = pagina(nav, TV, {"config": {"source": "llu", "lluEmail": "a@b.cl", "lluPassword": "x"}, "ui": ACEPTADO, "lectura": "error-transitorio"}, "transitorio")
        pg.wait_for_timeout(300)
        verificar(estado(pg) == "ok" and pg.is_visible("#problema"), "error transitorio: debe conservar la lectura y avisar discretamente")
        foto(pg, "22-error-transitorio-conserva-lectura")
        ctx.close()

        # 4) Menú, ajustes, gráfico, permiso y navegación con control remoto (TV sin PiP ni permiso)
        ctx, pg = pagina(nav, TV, {"config": dict(DEMO, demoScenario="alta"), "ui": ACEPTADO}, "menu")
        pg.wait_for_timeout(300)
        pg.keyboard.press("Enter")                       # OK abre el menú
        pg.wait_for_timeout(200)
        verificar(pg.is_visible("#dlgMenu"), "OK no abre el menú")
        verificar(not pg.is_visible("#itemNotif"), "TV: el interruptor de notificación debe estar oculto")
        verificar("falta el permiso" in pg.inner_text("#miniSub"), "menú no indica que falta el permiso")
        foco1 = pg.evaluate("document.activeElement.dataset.accion")
        pg.keyboard.press("ArrowDown")
        foco2 = pg.evaluate("document.activeElement.dataset.accion")
        pg.keyboard.press("ArrowRight")
        foco3 = pg.evaluate("document.activeElement.dataset.accion")
        verificar(foco1 == "grafico" and foco2 == "noche" and foco3 == "sensor",
                  f"navegación con flechas inesperada: {foco1} -> {foco2} -> {foco3}")
        pg.keyboard.press("ArrowUp")
        foto(pg, "30-menu", revisar=False)
        pg.evaluate("GV.back()")
        verificar(not pg.is_visible("#capa"), "Atrás no cierra el menú")
        verificar(pg.evaluate("GV.back()") is False, "Atrás en la pantalla principal debería pasar al modo miniatura (false)")

        pg.keyboard.press("Enter")
        pg.wait_for_timeout(150)
        pg.click('[data-accion="ajustes"]')
        pg.wait_for_timeout(150)
        foto(pg, "31-ajustes", revisar=False)
        pg.evaluate("document.querySelector('#dlgAjustes').scrollTop = 99999")
        foto(pg, "32-ajustes-abajo", revisar=False)
        pg.evaluate("while (GV.back()) {}")
        pg.keyboard.press("Enter")
        pg.wait_for_timeout(150)
        pg.click('[data-accion="grafico"]')
        pg.wait_for_timeout(200)
        verificar(pg.evaluate("(function(){var n=0,l=document.querySelectorAll('#grafico .graf-curva');for(var i=0;i<l.length;i++)n+=l[i].getAttribute('points').split(' ').length;return n})()") > 20, "gráfico sin puntos")
        verificar(pg.evaluate("document.querySelectorAll('#grafico .graf-ultimo').length") == 1, "gráfico sin la última lectura marcada")
        verificar("En rango" in pg.inner_text("#stats"), "gráfico sin estadísticas")
        foto(pg, "33-grafico-3h", revisar=False)
        pg.click('[data-horas="12"]')
        pg.wait_for_timeout(150)
        foto(pg, "34-grafico-12h", revisar=False)
        verificar(pg.evaluate("GlucoVistaAndroid.uiGet('horasGrafico')") == "12", "las horas elegidas en el gráfico no se guardan")
        verificar(pg.inner_text("#sparkTit") == "Últimas 12 horas", "la pantalla principal no sigue las horas elegidas")
        pg.click('[data-horas="3"]')   # volver a 3 h para el resto de las capturas
        pg.wait_for_timeout(150)
        verificar(pg.inner_text("#sparkTit") == "Últimas 3 horas", "la pantalla principal no vuelve a 3 horas")
        pg.evaluate("while (GV.back()) {}")
        pg.keyboard.press("Enter")
        pg.wait_for_timeout(150)
        pg.click('[data-accion="mini"]')
        pg.wait_for_timeout(200)
        verificar(pg.is_visible("#dlgPermiso"), "sin permiso: no muestra el aviso con el comando adb")
        verificar("adb shell appops set com.glucovista.app SYSTEM_ALERT_WINDOW allow" in pg.inner_text("#dlgPermiso"), "falta el comando adb")
        foto(pg, "35-falta-permiso-ventana-flotante", revisar=False)
        pg.evaluate("while (GV.back()) {}")
        # Atenuación nocturna
        pg.evaluate("datos.guardarConfig({nightMode: 'on', nightLevel: 50})")
        ctx.close()

        # Guardar ajustes sin escribir la contraseña no la borra (contrato del puente)
        ctx, pg = pagina(nav, TV, {"config": {"source": "llu", "lluEmail": "a@b.cl", "lluPassword": "secreta"}, "ui": ACEPTADO}, "clave")
        pg.wait_for_timeout(300)
        pg.keyboard.press("Enter")
        pg.wait_for_timeout(150)
        pg.click('[data-accion="ajustes"]')
        pg.wait_for_timeout(150)
        verificar(pg.input_value('[data-k="lluPassword"]') == "", "la contraseña aparece en el formulario")
        pg.fill("#ajNombre", "Tata")
        pg.click("#btnGuardar")
        pg.wait_for_timeout(300)
        verificar(pg.evaluate("JSON.parse(GlucoVistaAndroid.getConfig()).hasLluPassword") is True, "guardar sin contraseña la borró")
        verificar(pg.inner_text("#paciente") == "Tata", "el nombre a mostrar no se aplicó")
        ctx.close()

        # Brillo nocturno
        ctx, pg = pagina(nav, TV, {"config": dict(DEMO, nightMode="on", nightLevel=50), "ui": ACEPTADO}, "noche")
        pg.wait_for_timeout(1600)
        verificar(pg.evaluate("getComputedStyle(document.getElementById('atenuar')).opacity") != "0", "brillo nocturno no atenúa")
        foto(pg, "36-brillo-nocturno")
        ctx.close()

        # Controles M3 con el control remoto: deslizador (izq/der cambia el valor) e interruptores
        ctx, pg = pagina(nav, TV, {"config": dict(DEMO), "ui": ACEPTADO}, "controles")
        pg.wait_for_timeout(300)
        pg.keyboard.press("Enter")
        pg.wait_for_timeout(150)
        pg.click('[data-accion="ajustes"]')
        pg.wait_for_timeout(150)
        pg.focus("#ajUB")
        pg.keyboard.press("ArrowRight")
        pg.keyboard.press("ArrowRight")
        verificar(pg.input_value("#ajUB") == "57", f"deslizador con flechas: {pg.input_value('#ajUB')}")
        verificar(pg.evaluate("document.activeElement.id") == "ajUB", "izquierda/derecha no deben sacar el foco del deslizador")
        verificar(pg.inner_text("#vUB") == "57", "la etiqueta del deslizador no se actualizó")
        verificar("Android 10" in pg.inner_text("#ajBootSub"), "falta explicar el permiso para abrir al encender")
        pg.click("#ajBurn")
        pg.click("#ajBoot")
        verificar(pg.get_attribute("#ajBurn", "aria-checked") == "false", "el interruptor no cambia")
        pg.click("#btnGuardar")
        pg.wait_for_timeout(200)
        c = pg.evaluate("JSON.parse(GlucoVistaAndroid.getConfig())")
        verificar(c.get("burnIn") is False and c.get("openOnBoot") is True and c.get("urgLow") == 57,
                  f"ajustes nuevos no se guardaron: {c.get('burnIn')}, {c.get('openOnBoot')}, {c.get('urgLow')}")
        ctx.close()

        # Protección contra pantalla quemada: el contenido se desplaza cada 3 minutos
        ctx = nav.new_context(**TV)
        pg = ctx.new_page()
        pg.clock.install()
        pg.add_init_script(script="window.__GV_MOCK = " + json.dumps({"config": dict(DEMO), "ui": ACEPTADO}) + ";")
        pg.add_init_script(path=str(MOCK))
        pg.goto(WEB)
        pg.clock.run_for(1000)
        antes = pg.evaluate("document.getElementById('vista').style.transform")
        pg.clock.run_for(3 * 60 * 1000 + 2000)
        despues = pg.evaluate("document.getElementById('vista').style.transform")
        verificar(antes == "" and "translate" in despues, f"protección contra quemado: '{antes}' -> '{despues}'")
        ctx.close()

        # 5) Vista compacta (ventana 16:9 pequeña, como PiP)
        for esc, nombre in [("alta", "40-compacta"), ("sindatos", "41-compacta-sin-datos")]:
            ctx, pg = pagina(nav, COMPACTA, {"config": dict(DEMO, demoScenario=esc), "ui": ACEPTADO}, nombre)
            pg.evaluate("GV.setCompact(true)")
            pg.wait_for_timeout(300)
            verificar(not pg.is_visible("#paciente") and not pg.is_visible("#btnMenu"), f"{nombre}: la vista compacta muestra extras")
            foto(pg, nombre)
            ctx.close()

        # 7) Personalización: estilos, modos, alto contraste, paletas, unidades y tamaños (TV)
        variantes = [
            ("70-material-claro", {"appearanceMode": "claro"}, "rango"),
            ("71-iphone-oscuro", {"style": "ios"}, "alta"),
            ("72-iphone-claro", {"style": "ios", "appearanceMode": "claro"}, "baja"),
            ("73-alto-contraste", {"highContrast": True, "numberSize": "grande"}, "urgbaja"),
            ("74-alto-contraste-claro", {"highContrast": True, "appearanceMode": "claro"}, "rango"),
            ("75-alto-contraste-sin-datos", {"highContrast": True}, "sindatos"),
            ("76-daltonismo", {"palette": "daltonismo"}, "rango"),
            ("77-daltonismo-baja", {"palette": "daltonismo"}, "baja"),
            ("78-personalizada", {"palette": "personalizada", "customColors": "#FF0000,#FF8800,#0072B2,#F0E442,#CC79A7"}, "rango"),
            ("79-mmol", {"units": "mmol"}, "alta"),
            ("80-numero-enorme", {"numberSize": "enorme"}, "urgalta"),
            ("81-iphone-claro-sin-datos", {"style": "ios", "appearanceMode": "claro"}, "sindatos"),
            ("82-pastel-claro", {"palette": "pastel", "appearanceMode": "claro"}, "alta"),
        ]
        for nombre, extra, esc in variantes:
            ctx, pg = pagina(nav, TV, {"config": dict(DEMO, demoScenario=esc, **extra), "ui": ACEPTADO}, nombre)
            pg.wait_for_timeout(300)
            clases = pg.evaluate("document.body.className")
            if extra.get("style") == "ios":
                verificar("e-ios" in clases, f"{nombre}: falta el estilo iPhone ({clases})")
            if extra.get("appearanceMode") == "claro":
                verificar("claro" in clases.split(), f"{nombre}: no está en modo claro")
            if extra.get("highContrast"):
                verificar(" ac" in " " + clases, f"{nombre}: no aplica alto contraste")
                verificar(pg.evaluate("getComputedStyle(document.getElementById('hero')).borderTopWidth") == "6px", f"{nombre}: el héroe no tiene borde grueso")
            if extra.get("palette") in ("daltonismo",) or extra.get("highContrast"):
                if esc != "sindatos":
                    verificar(pg.is_visible(".ico-rango"), f"{nombre}: falta el ícono del rango")
            if extra.get("units") == "mmol":
                verificar(pg.inner_text("#valor") == "11,9" and pg.inner_text("#unidad") == "mmol/L", f"{nombre}: unidades: {pg.inner_text('#valor')}")
            if extra.get("palette") == "personalizada":
                verificar(pg.evaluate("!!document.getElementById('temaPers') && document.getElementById('temaPers').textContent.length > 1000"), f"{nombre}: no se generó el CSS de la paleta propia")
                bg = pg.evaluate("getComputedStyle(document.getElementById('hero')).backgroundColor")
                verificar(bg not in ("rgba(0, 0, 0, 0)", "transparent"), f"{nombre}: la paleta propia no colorea el héroe ({bg})")
            foto(pg, nombre)
            ctx.close()

        # Pantalla de Apariencia, vista previa, temas predefinidos, paleta propia, exportar/importar
        ctx, pg = pagina(nav, TV, {"config": dict(DEMO), "ui": ACEPTADO}, "apariencia")
        pg.wait_for_timeout(300)
        pg.keyboard.press("Enter")
        pg.wait_for_timeout(150)
        pg.click('[data-accion="apariencia"]')
        pg.wait_for_timeout(200)
        verificar(pg.is_visible("#dlgApariencia"), "no abre Apariencia")
        foto(pg, "83-apariencia", revisar=False)
        pg.click('#presets [data-preset="3"]')      # iPhone claro
        pg.wait_for_timeout(200)
        clases = pg.evaluate("document.body.className")
        verificar("e-ios" in clases and "claro" in clases.split(), f"vista previa del tema predefinido: {clases}")
        verificar(pg.evaluate("JSON.parse(GlucoVistaAndroid.getConfig()).style") == "material", "la vista previa no debe guardar sola")
        foto(pg, "84-apariencia-vista-previa-iphone-claro", revisar=False)
        pg.click('#segPaleta [data-paleta="personalizada"]')
        pg.wait_for_timeout(150)
        pg.fill('.pers-hex[data-i="2"]', "#F4F4F4")
        pg.wait_for_timeout(150)
        verificar("contraste" in pg.inner_text("#avisoPers2").lower(), "no avisa del poco contraste de un color propio: " + pg.inner_text("#avisoPers2"))
        pg.click('#apPers .muestra[data-i="1"][data-color="#FF4D6A"]')
        pg.wait_for_timeout(150)
        verificar("parece" in pg.inner_text("#avisoPers1").lower(), "no avisa de colores parecidos")
        pg.evaluate("document.getElementById('toast').hidden = true; document.querySelector('#segPaleta').scrollIntoView()")
        foto(pg, "85-apariencia-paleta-propia", revisar=False)
        codigo = pg.input_value("#apCodigo")
        verificar(codigo.startswith("GV1-IC") and len(codigo) < 50, f"código del tema: {codigo}")
        pg.click("#btnGuardarAp")
        pg.wait_for_timeout(200)
        c = pg.evaluate("JSON.parse(GlucoVistaAndroid.getConfig())")
        verificar(c.get("style") == "ios" and c.get("palette") == "personalizada" and c.get("appearanceMode") == "claro", f"no se guardó la apariencia: {c.get('style')}, {c.get('palette')}")
        foto(pg, "86-tema-guardado-ios-claro-propio")
        ctx.close()
        # Apariencia → Ventana flotante: vista previa en vivo y guardado (tamaño, opacidad, posición)
        ctx, pg = pagina(nav, TV, {"config": dict(DEMO), "ui": ACEPTADO}, "ventana-ajustes")
        pg.wait_for_timeout(300)
        pg.keyboard.press("Enter")
        pg.wait_for_timeout(150)
        pg.click('[data-accion="apariencia"]')
        pg.wait_for_timeout(200)
        pg.evaluate("document.getElementById('apVentana').scrollIntoView()")
        pg.wait_for_timeout(150)
        w0 = pg.evaluate("document.getElementById('vfCanvas').offsetWidth")
        verificar(w0 > 80 and "on" in pg.get_attribute('#segVfTam [data-vft="mediano"]', "class"), f"vista previa de la ventana flotante: ancho {w0}")
        verificar("on" in pg.get_attribute('#segVfPos [data-vfp="ar-izq"]', "class"), "posición por defecto: arriba a la izquierda")
        r0 = pg.evaluate("(function(){var c=document.getElementById('vfCanvas'),b=document.getElementById('vfPrevia');return [c.offsetLeft, c.offsetTop, b.clientWidth, b.clientHeight];})()")
        verificar(r0[0] < r0[2] * 0.06 and r0[1] < r0[3] * 0.08, f"vista previa arriba a la izquierda en la zona segura: {r0}")
        pg.click('#segVfTam [data-vft="grande"]')
        pg.click('#segVfPos [data-vfp="ab-izq"]')
        pg.evaluate("var i=document.getElementById('apVfOpac'); i.value=50; i.dispatchEvent(new Event('input'));")
        pg.wait_for_timeout(150)
        w1 = pg.evaluate("document.getElementById('vfCanvas').offsetWidth")
        pos = pg.evaluate("(function(){var c=document.getElementById('vfCanvas'),b=document.getElementById('vfPrevia');return [c.offsetLeft, c.offsetTop + c.offsetHeight, b.clientWidth, b.clientHeight];})()")
        verificar(w1 > w0 * 1.2, f"tamaño grande no agranda la vista previa: {w0} -> {w1}")
        verificar(pos[0] < pos[2] * 0.06 and pos[1] > pos[3] * 0.9 and pos[1] <= pos[3], f"posición abajo-izquierda dentro de la pantalla: {pos}")
        verificar(pg.is_visible("#vfOpacAyuda"), "con 50 % debe explicar que el texto se apoya en su sombra")
        verificar(pg.inner_text("#vVfOpac") == "50 %", "etiqueta de la opacidad")
        pg.click('#segPrev [data-prev="viejo"]')
        pg.evaluate("document.getElementById('apVentana').scrollIntoView()")
        foto(pg, "99-apariencia-ventana-flotante", revisar=False)
        pg.click("#btnGuardarAp")
        pg.wait_for_timeout(200)
        cv = pg.evaluate("JSON.parse(GlucoVistaAndroid.getConfig())")
        verificar(cv.get("floatSize") == "grande" and cv.get("floatPos") == "ab-izq" and int(cv.get("floatOpacity")) == 50, f"no se guardó la ventana flotante: {cv.get('floatSize')}, {cv.get('floatPos')}, {cv.get('floatOpacity')}")
        ctx.close()
        # 2.4.0: seis posiciones, distancia al borde y «Probar en pantalla»
        ctx, pg = pagina(nav, TV, {"config": dict(DEMO), "ui": ACEPTADO, "plat": {"overlayPermission": True}}, "ventana-posiciones")
        pg.wait_for_timeout(300)
        pg.keyboard.press("Enter"); pg.wait_for_timeout(150)
        pg.click('[data-accion="apariencia"]'); pg.wait_for_timeout(200)
        pg.evaluate("document.getElementById('segVfPos').scrollIntoView({block: 'center'})")
        pg.focus('#segVfPos [data-vfp="ar-izq"]')
        pg.keyboard.press("ArrowRight"); pg.wait_for_timeout(80)
        verificar(pg.evaluate("document.activeElement.getAttribute('data-vfp')") == "ar-cen", "cuadrícula: derecha pasa a «arriba centro»")
        pg.keyboard.press("ArrowDown"); pg.wait_for_timeout(80)
        verificar(pg.evaluate("document.activeElement.getAttribute('data-vfp')") == "ab-cen", "cuadrícula: abajo pasa a «abajo centro»")
        pg.keyboard.press("Enter"); pg.wait_for_timeout(150)
        c1 = pg.evaluate("(function(){var c=document.getElementById('vfCanvas'),b=document.getElementById('vfPrevia');return [c.offsetLeft + c.offsetWidth / 2, b.clientWidth / 2, c.offsetTop + c.offsetHeight, b.clientHeight];})()")
        verificar(abs(c1[0] - c1[1]) <= 2 and c1[2] <= c1[3], f"abajo al centro: centrada y dentro: {c1}")
        verificar(pg.evaluate("document.getElementById('apVfDx').disabled") is True, "centrada: sin distancia lateral")
        pg.evaluate("var i=document.getElementById('apVfDy'); i.value=0; i.dispatchEvent(new Event('input'));")
        pg.wait_for_timeout(100)
        c2 = pg.evaluate("(function(){var c=document.getElementById('vfCanvas'),b=document.getElementById('vfPrevia');return [c.offsetTop + c.offsetHeight, b.clientHeight];})()")
        verificar(abs(c2[0] - c2[1]) <= 1, f"distancia 0: pegada al borde inferior: {c2}")
        verificar(pg.inner_text("#vVfDy") == "0,0 %", "etiqueta de la distancia: " + pg.inner_text("#vVfDy"))
        pg.click('#segVfPos [data-vfp="ar-der"]'); pg.wait_for_timeout(100)
        pg.click("#btnVfAuto"); pg.wait_for_timeout(100)
        verificar("zona segura" in pg.inner_text("#vVfDx"), "volver a la zona segura")
        pg.evaluate("document.getElementById('segVfPos').scrollIntoView({block: 'start'})")
        foto(pg, "71-ventana-flotante-posiciones", revisar=False)
        # Probar en pantalla: flechas mueven, OK guarda
        pg.click("#btnVfProbar"); pg.wait_for_timeout(150)
        verificar(pg.is_visible("#vfProbando") and any(x.startswith("previewFloating") for x in pg.evaluate("window.__mockLlamadas")), "«Probar en pantalla» muestra la ventana real")
        for _ in range(3): pg.keyboard.press("ArrowLeft"); pg.wait_for_timeout(40)
        pg.keyboard.press("ArrowDown"); pg.wait_for_timeout(60)
        ap = pg.evaluate("window.__ultimaPrueba")
        verificar(ap and ap["floatDx"] == 65 and ap["floatDy"] == 50, f"flechas en la prueba: derecha anclada, 3 a la izquierda y 1 abajo: {ap}")
        foto(pg, "72-ventana-flotante-probando", revisar=False)
        pg.keyboard.press("Enter"); pg.wait_for_timeout(150)
        cfgv = pg.evaluate("JSON.parse(GlucoVistaAndroid.getConfig())")
        verificar(cfgv.get("floatPos") == "ar-der" and cfgv.get("floatDx") == 65 and cfgv.get("floatDy") == 50 and cfgv.get("floatPosSet") is True,
                  f"OK guarda la posición de la prueba: {cfgv.get('floatPos')} {cfgv.get('floatDx')} {cfgv.get('floatDy')}")
        verificar(not pg.is_visible("#vfProbando") and "stopFloatingPreview" in pg.evaluate("window.__mockLlamadas"), "la prueba termina al guardar")
        ctx.close()
        # Sin permiso de superposición: se explica
        ctx, pg = pagina(nav, TV, {"config": dict(DEMO), "ui": ACEPTADO}, "ventana-sin-permiso")
        pg.wait_for_timeout(300)
        pg.keyboard.press("Enter"); pg.wait_for_timeout(150)
        pg.click('[data-accion="apariencia"]'); pg.wait_for_timeout(200)
        pg.click("#btnVfProbar"); pg.wait_for_timeout(200)
        verificar(pg.is_visible("#dlgPermiso"), "sin permiso: «Probar en pantalla» explica el permiso")
        ctx.close()
        # Teléfono vertical: la vista previa respeta la forma de la pantalla
        tel_dev = dict(p.devices["iPhone 13"]); tel_dev.pop("default_browser_type", None)
        ctx, pg = pagina(nav, tel_dev, {"config": dict(DEMO), "ui": ACEPTADO,
                         "plat": {"isTv": False, "pip": True, "miniMode": "pip", "notifSupported": True, "screenW": 1080, "screenH": 2400, "density": 2.625}}, "ventana-tel")
        pg.wait_for_timeout(300)
        pg.click("#btnMenu"); pg.wait_for_timeout(200)
        pg.click('[data-accion="apariencia"]'); pg.wait_for_timeout(300)
        pg.evaluate("document.getElementById('apVentana').scrollIntoView({block: 'start'})")
        dims = pg.evaluate("[document.getElementById('vfPrevia').clientWidth, document.getElementById('vfPrevia').clientHeight]")
        verificar(dims[1] > dims[0] * 1.8, f"teléfono vertical: vista previa alta: {dims}")
        foto(pg, "73-telefono-ventana-flotante-previa", revisar=False)
        ctx.close()
        # Importar el código en "otro equipo"
        ctx, pg = pagina(nav, TV, {"config": dict(DEMO), "ui": ACEPTADO}, "importar")
        pg.wait_for_timeout(300)
        pg.keyboard.press("Enter")
        pg.wait_for_timeout(150)
        pg.click('[data-accion="apariencia"]')
        pg.wait_for_timeout(150)
        pg.click("#btnImportar")
        pg.wait_for_timeout(150)
        pg.fill("#impCodigo", "GV1-XXXX")
        pg.click("#btnAplicarCod")
        pg.wait_for_timeout(150)
        verificar(pg.is_visible("#impResultado") and "formato" in pg.inner_text("#impResultado"), "no rechaza un código inválido")
        foto(pg, "87-importar-tema-error", revisar=False)
        pg.fill("#impCodigo", codigo)
        pg.click("#btnAplicarCod")
        pg.wait_for_timeout(250)
        verificar(pg.is_visible("#dlgApariencia") and pg.input_value("#apCodigo") == codigo, "importar no aplica el tema en la vista previa")
        pg.click("#btnGuardarAp")
        pg.wait_for_timeout(200)
        c2 = pg.evaluate("JSON.parse(GlucoVistaAndroid.getConfig())")
        verificar(c2.get("customColors") == c.get("customColors") and c2.get("style") == "ios", "el tema importado no coincide con el exportado")
        ctx.close()

        # Unidades en Ajustes: deslizadores en mmol/L sin alterar los valores guardados
        ctx, pg = pagina(nav, TV, {"config": dict(DEMO, units="mmol"), "ui": ACEPTADO}, "mmol-ajustes")
        pg.wait_for_timeout(300)
        pg.keyboard.press("Enter")
        pg.wait_for_timeout(150)
        pg.click('[data-accion="ajustes"]')
        pg.wait_for_timeout(200)
        verificar(pg.inner_text("#vUB") == "3,1" and "mmol/L" in pg.inner_text("#tRangos"), f"rangos en mmol/L: {pg.inner_text('#vUB')}")
        pg.evaluate("document.getElementById('tRangos').scrollIntoView()")
        foto(pg, "88-ajustes-rangos-mmol", revisar=False)
        pg.click("#btnGuardar")
        pg.wait_for_timeout(200)
        c3 = pg.evaluate("JSON.parse(GlucoVistaAndroid.getConfig())")
        verificar(c3.get("urgLow") == 55 and c3.get("low") == 70 and c3.get("high") == 180 and c3.get("urgHigh") == 250,
                  f"guardar en mmol/L alteró los rangos: {c3.get('urgLow')} {c3.get('low')} {c3.get('high')} {c3.get('urgHigh')}")
        ctx.close()

        # Modo automático: sigue al sistema en Android 10+ y cambia en vivo
        ctx, pg = pagina(nav, TV, {"config": dict(DEMO, appearanceMode="auto"), "ui": ACEPTADO, "plat": {"sdk": 31, "systemDark": False}}, "auto")
        pg.wait_for_timeout(300)
        verificar("claro" in pg.evaluate("document.body.className").split(), "automático no sigue al sistema claro")
        pg.evaluate("GV.nativeEvent('modo-sistema', true)")
        verificar("claro" not in pg.evaluate("document.body.className").split(), "no cambia al modo oscuro del sistema en vivo")
        ctx.close()

        # 8) Alertas: ajustes, alerta activa con botón silenciar (control remoto), silenciada, sin datos
        ctx, pg = pagina(nav, TV, {"config": dict(DEMO), "ui": ACEPTADO}, "alertas-ajustes")
        pg.wait_for_timeout(300)
        pg.keyboard.press("Enter")
        pg.wait_for_timeout(150)
        pg.click('[data-accion="alertas"]')
        pg.wait_for_timeout(200)
        verificar(pg.is_visible("#dlgAlertas") and "secundarias" in pg.inner_text("#dlgAlertas"), "pantalla de alertas con el aviso")
        verificar("TV apagado" in pg.inner_text("#alSinPantalla"), "TV: avisa que apagado no suenan las alertas")
        verificar(pg.get_attribute('#alTipos [data-al="ub"]', "aria-checked") == "true", "urgente baja activada por defecto")
        verificar(not pg.is_visible("#alPantallaSec"), "TV: sin la opción de pantalla apagada")
        foto(pg, "90-alertas-ajustes", revisar=False)
        pg.click('#alTipos [data-al="b"]')
        pg.click('#alTipos [data-al="sindatos"]')
        pg.select_option('[data-al-son="b"]', "campana")
        pg.click('[data-al-probar="b"]')
        verificar("probar:campana:80" in pg.evaluate("window.__mockLlamadas.join(',')"), "Probar reproduce el sonido elegido")
        pg.click("#alElegir")
        pg.wait_for_timeout(100)
        verificar("Radar" in pg.inner_text("#alSistemaSub"), "selector de sonido del sistema")
        pg.evaluate("document.querySelector('#alOp-b').scrollIntoView()")
        foto(pg, "91-alertas-tipos", revisar=False)
        pg.click("#alQuiet")
        pg.click("#btnGuardarAl")
        pg.wait_for_timeout(150)
        c = pg.evaluate("JSON.parse(GlucoVistaAndroid.getConfig())")
        verificar(c["alerts"]["b"]["on"] and c["alerts"]["b"]["sound"] == "campana" and c["alerts"]["sindatos"]["on"] and c["alertQuiet"], "no se guardaron las alertas")
        verificar("parar" in pg.evaluate("window.__mockLlamadas.join(',')"), "al cerrar se detiene el sonido de prueba")
        ctx.close()

        alerta_ub = {"activa": "ub", "nombre": "Urgente baja", "mensaje": "Urgente baja: 49 mg/dL ↓", "color": "ub", "repiteMin": 5}
        ctx, pg = pagina(nav, TV, {"config": dict(DEMO, demoScenario="urgbaja"), "ui": ACEPTADO, "alerta": alerta_ub}, "alerta-tv")
        pg.wait_for_timeout(400)
        verificar(pg.is_visible("#alerta") and pg.is_visible("#btnEntendido") and pg.is_visible("#btnSil30"), "no se ve la alerta activa")
        verificar(pg.evaluate("document.activeElement.id") == "btnEntendido", "el foco no está en «Entendido» (control remoto)")
        foto(pg, "92-alerta-activa-tv")
        pg.keyboard.press("Enter")       # OK del control remoto
        pg.wait_for_timeout(200)
        verificar("entendido" in pg.evaluate("window.__mockLlamadas.join(',')"), "OK no marcó «Entendido»")
        verificar(not pg.is_visible("#btnEntendido") and "vuelve a sonar a las" in pg.inner_text("#alertaMsg"), "no muestra el estado entendido (urgente baja: 30 min)")
        foto(pg, "92b-alerta-entendida-tv")
        pg.click("#btnSil30")
        pg.wait_for_timeout(200)
        verificar("snooze:30" in pg.evaluate("window.__mockLlamadas.join(',')"), "no silenció 30 min")
        verificar(pg.is_visible("#btnReanudar") and "silenciada hasta" in pg.inner_text("#alertaMsg"), "no muestra el estado silenciado")
        foto(pg, "93-alerta-silenciada-tv")
        ctx.close()

        alerta_sd = {"activa": "sindatos", "nombre": "Sin datos", "mensaje": "Sin datos hace 25 min", "color": "viejo", "repiteMin": 30}
        ctx, pg = pagina(nav, TV, {"config": dict(DEMO, demoScenario="sindatos"), "ui": ACEPTADO, "alerta": alerta_sd}, "alerta-sd")
        pg.wait_for_timeout(400)
        verificar("alerta-neutra" in pg.get_attribute("#alerta", "class"), "alerta sin datos con colores neutros")
        foto(pg, "94-alerta-sin-datos-tv")
        ctx.close()

        ctx, pg = pagina(nav, TV, {"config": dict(DEMO, demoScenario="urgbaja", highContrast=True, appearanceMode="claro", units="mmol"), "ui": ACEPTADO,
                                   "alerta": dict(alerta_ub, mensaje="Urgente baja: 2,7 mmol/L ↓")}, "alerta-ac")
        pg.wait_for_timeout(400)
        foto(pg, "95-alerta-alto-contraste-claro-mmol")
        ctx.close()

        ctx, pg = pagina(nav, TV, {"config": dict(DEMO, source="llu", lluEmail="a@b.cl", secretLost=True), "ui": ACEPTADO,
                                   "plat": {"secretsLost": True}}, "clave-perdida")
        pg.wait_for_timeout(400)
        verificar(pg.is_visible("#dlgClave"), "no avisa que hay que volver a escribir la contraseña")
        foto(pg, "96-contrasena-perdida", revisar=False)
        pg.click("#btnIrAjustes")
        pg.wait_for_timeout(150)
        verificar(pg.is_visible("#dlgAjustes"), "«Ir a Ajustes» no abre Ajustes")
        ctx.close()

        # Ventana flotante: render de prueba con los mismos colores que la app nativa
        renders_ventana(nav)

        # 6) Teléfono (iPhone 13) vertical y horizontal, con notificación disponible
        iphone = dict(p.devices["iPhone 13"])
        iphone.pop("default_browser_type", None)
        telefono = {"isTv": False, "pip": True, "miniMode": "pip", "notifSupported": True}
        for esc, nombre, horizontal in [("rango", "50-telefono-vertical", False), ("baja", "51-telefono-horizontal", True),
                                        ("sindatos", "52-telefono-vertical-sin-datos", False)]:
            c = dict(iphone)
            if horizontal:
                c["viewport"] = {"width": iphone["viewport"]["height"], "height": iphone["viewport"]["width"]}
                c.pop("screen", None)
            ctx, pg = pagina(nav, c, {"config": dict(DEMO, demoScenario=esc), "ui": ACEPTADO, "plat": telefono}, nombre)
            pg.wait_for_timeout(300)
            foto(pg, nombre)
            ctx.close()
        for nombre, extra, esc, horizontal in [("55-telefono-iphone-claro", {"style": "ios", "appearanceMode": "claro"}, "rango", False),
                                               ("56-telefono-alto-contraste", {"highContrast": True}, "alta", False),
                                               ("57-telefono-material-claro-mmol", {"appearanceMode": "claro", "units": "mmol"}, "baja", True)]:
            c = dict(iphone)
            if horizontal:
                c["viewport"] = {"width": iphone["viewport"]["height"], "height": iphone["viewport"]["width"]}
                c.pop("screen", None)
            ctx, pg = pagina(nav, c, {"config": dict(DEMO, demoScenario=esc, **extra), "ui": ACEPTADO, "plat": telefono}, nombre)
            pg.wait_for_timeout(300)
            foto(pg, nombre)
            ctx.close()
        ctx, pg = pagina(nav, iphone, {"config": dict(DEMO, demoScenario="urgbaja"), "ui": ACEPTADO, "plat": telefono,
                                       "alerta": {"activa": "ub", "nombre": "Urgente baja", "mensaje": "Urgente baja: 49 mg/dL ↓", "color": "ub", "repiteMin": 5}}, "alerta-tel")
        pg.wait_for_timeout(400)
        foto(pg, "59-telefono-alerta-activa")
        ctx.close()

        # Diseños 2.5 y 2.6 (Aurora, Instrumento, Capas, Curva, Brisa): TV en rango, TV claro, teléfono con urgente baja
        alerta_tel = {"activa": "ub", "nombre": "Urgente baja", "mensaje": "Urgente baja: 49 mg/dL ↓", "color": "ub", "repiteMin": 5}
        for n, dis in enumerate(["aurora", "instrumento", "capas", "curva", "brisa"]):
            for sufijo, disp, extra, esc, al in [("tv", TV, {}, "rango", None), ("tv-claro", TV, {"appearanceMode": "claro"}, "alta", None),
                                                 ("telefono", iphone, {}, "urgbaja", alerta_tel)]:
                nombre = f"D{n + 1}-diseno-{dis}-{sufijo}"
                datos_p = {"config": dict(DEMO, demoScenario=esc, style=dis, **extra), "ui": ACEPTADO}
                if disp is iphone:
                    datos_p["plat"] = telefono
                if al:
                    datos_p["alerta"] = al
                ctx, pg = pagina(nav, disp, datos_p, nombre)
                pg.wait_for_timeout(400)
                clases = pg.evaluate("document.body.className").split()
                verificar("d-" + dis in clases and "e-material" in clases, f"{nombre}: falta el diseño ({clases})")
                caja = pg.evaluate("(function(){var h=document.getElementById('hero').getBoundingClientRect(),l=document.getElementById('lectura').getBoundingClientRect();"
                                   "return [h.left,h.top,h.right,h.bottom,l.left,l.top,l.right,l.bottom];})()")
                verificar(caja[4] >= caja[0] - 1 and caja[6] <= caja[2] + 1 and caja[5] >= caja[1] - 1 and caja[7] <= caja[3] + 1,
                          f"{nombre}: el número se sale de la tarjeta {caja}")
                foto(pg, nombre)
                ctx.close()
        for n, dis in enumerate(["aurora", "instrumento", "capas", "curva", "brisa"]):
            nombre = f"D{n + 1}-diseno-{dis}-miniatura"
            ctx, pg = pagina(nav, COMPACTA, {"config": dict(DEMO, demoScenario="rango", style=dis), "ui": ACEPTADO}, nombre)
            pg.evaluate("GV.setCompact(true)")
            pg.wait_for_timeout(300)
            clases = pg.evaluate("document.body.className").split()
            verificar("compacto" in clases and "d-" + dis in clases, f"{nombre}: la miniatura no usa el diseño ({clases})")
            foto(pg, nombre)
            ctx.close()

        # Regresión 2.5.0: guardar un tema desde el menú vuelve a la pantalla principal, y otro tema quita la atenuación de Velador
        ctx, pg = pagina(nav, iphone, {"config": dict(DEMO), "ui": ACEPTADO, "plat": telefono}, "temas-velador")
        presets = pg.evaluate("[].map.call(document.querySelectorAll('#presets .preset b'), function (b) { return b.textContent; })") or []
        def tema(nombre_tema):
            pg.click("#btnMenu"); pg.wait_for_timeout(150)
            pg.click('[data-accion="apariencia"]'); pg.wait_for_timeout(250)
            nombres = pg.evaluate("[].map.call(document.querySelectorAll('#presets .preset b'), function (b) { return b.textContent; })")
            pg.click(f'[data-preset="{nombres.index(nombre_tema)}"]'); pg.wait_for_timeout(150)
            pg.click("#btnGuardarAp"); pg.wait_for_timeout(250)
        tema("Velador")
        verificar(pg.evaluate("document.getElementById('capa').hidden"), "al guardar el tema no se vuelve a la pantalla principal")
        verificar(float(pg.evaluate("document.getElementById('atenuar').style.opacity") or 0) > 0.5, "Velador no atenúa la pantalla")
        tema("Capas")
        verificar(float(pg.evaluate("document.getElementById('atenuar').style.opacity") or 0) == 0, "después de Velador, otro tema sigue con la pantalla atenuada")
        verificar("d-capas" in pg.evaluate("document.body.className"), "el tema guardado no se aplica en la pantalla principal")
        ctx.close()
        # La atenuación de Velador es parte del tema: cambiar solo el estilo (o venir de una versión anterior) también la quita
        VELADOR = dict(DEMO, style="material", appearanceMode="oscuro", palette="pastel", highContrast=False, nightMode="on", nightLevel=75)
        for nombre_caso, conf, accion in [("velador-estilo", VELADOR, '#segEstilo [data-estilo="capas"]'),
                                          ("velador-heredado", dict(VELADOR, style="aurora", palette="estandar"), None)]:
            ctx, pg = pagina(nav, iphone, {"config": conf, "ui": ACEPTADO, "plat": telefono}, nombre_caso)
            pg.click("#btnMenu"); pg.wait_for_timeout(150)
            pg.click('[data-accion="apariencia"]'); pg.wait_for_timeout(250)
            if accion: pg.click(accion); pg.wait_for_timeout(150)
            pg.click("#btnGuardarAp"); pg.wait_for_timeout(250)
            verificar(float(pg.evaluate("document.getElementById('atenuar').style.opacity") or 0) == 0, f"{nombre_caso}: la atenuación de Velador sigue al dejar ese tema")
            ctx.close()
        ctx, pg = pagina(nav, iphone, {"config": VELADOR, "ui": ACEPTADO, "plat": telefono}, "velador-sigue")
        pg.click("#btnMenu"); pg.wait_for_timeout(150)
        pg.click('[data-accion="apariencia"]'); pg.wait_for_timeout(250)
        pg.click("#btnGuardarAp"); pg.wait_for_timeout(250)
        verificar(float(pg.evaluate("document.getElementById('atenuar').style.opacity") or 0) > 0.5, "guardar Velador sin cambios no debe quitar su atenuación")
        ctx.close()
        # La atenuación va debajo de los diálogos: Apariencia avisa que la pantalla principal se verá oscura y permite quitarla
        ctx, pg = pagina(nav, iphone, {"config": dict(DEMO, nightMode="on", nightLevel=90), "ui": ACEPTADO, "plat": telefono}, "atenuada")
        pg.click("#btnMenu"); pg.wait_for_timeout(150)
        pg.click('[data-accion="apariencia"]'); pg.wait_for_timeout(250)
        verificar(pg.is_visible("#apAtenuada") and "90 %" in pg.inner_text("#apAtenuadaTxt"), "Apariencia no avisa que la pantalla está atenuada")
        foto(pg, "D10-telefono-aviso-atenuada", revisar=False)
        pg.click("#btnQuitarAtenuar"); pg.wait_for_timeout(150)
        verificar(not pg.is_visible("#apAtenuada"), "el aviso de atenuación sigue tras quitarla")
        pg.click("#btnGuardarAp"); pg.wait_for_timeout(250)
        verificar(float(pg.evaluate("document.getElementById('atenuar').style.opacity") or 0) == 0, "«Quitar la atenuación» no la quita al guardar")
        ctx.close()

        # Miniatura automática en teléfonos: oferta tras cerrar el PiP y aviso de la migración 2.5.0
        ctx, pg = pagina(nav, iphone, {"config": dict(DEMO), "ui": ACEPTADO, "plat": dict(telefono, autoMini=True, pipCerrada=True, notifEnabled=True)}, "pip-cerrada")
        pg.wait_for_timeout(300)
        verificar(pg.is_visible("#dlgMini") and "notificación" in pg.inner_text("#miniNotifTxt"), "tras cerrar el PiP no se ofrece apagar la miniatura automática")
        foto(pg, "D9-telefono-oferta-sin-miniatura")
        pg.click("#btnMiniNo")
        pg.wait_for_timeout(200)
        verificar("autoMini:false" in pg.evaluate("window.__mockLlamadas.join(',')") and not pg.is_visible("#dlgMini"), "«No abrirla sola» no apagó la miniatura automática")
        pg.evaluate("GV.nativeEvent('pip-cerrada')")
        pg.wait_for_timeout(200)
        verificar(not pg.is_visible("#dlgMini"), "la oferta se repite después de responder")
        ctx.close()
        ctx, pg = pagina(nav, iphone, {"config": dict(DEMO), "ui": ACEPTADO, "plat": dict(telefono, autoMiniApagada250=True)}, "mini-250")
        pg.wait_for_timeout(300)
        verificar(pg.is_visible("#toast") and "miniatura" in pg.inner_text("#toast"), "no se avisa que la 2.5.0 apagó la miniatura automática")
        ctx.close()
        ctx, pg = pagina(nav, TV, {"config": dict(DEMO, demoScenario="rango", style="capas", highContrast=True), "ui": ACEPTADO}, "diseno-ac")
        pg.wait_for_timeout(300)
        verificar("d-capas" not in pg.evaluate("document.body.className"), "en alto contraste no debe aplicarse el diseño")
        ctx.close()
        ctx, pg = pagina(nav, iphone, {"config": dict(DEMO), "ui": ACEPTADO, "plat": dict(telefono, screenOffAlerts=True)}, "alertas-tel")
        pg.wait_for_timeout(300)
        pg.click("#btnMenu")
        pg.wait_for_timeout(150)
        pg.click('[data-accion="alertas"]')
        pg.wait_for_timeout(200)
        verificar(pg.is_visible("#alPantallaSec"), "teléfono: falta la opción de pantalla apagada")
        pg.click("#alPantalla")
        pg.evaluate("document.getElementById('alPantallaSec').scrollIntoView()")
        verificar("Con la pantalla apagada no suenan" in pg.inner_text("#alSinPantalla"), "teléfono: avisa de la pantalla apagada")
        foto(pg, "60-telefono-alertas-pantalla-apagada", revisar=False)
        ctx.close()
        ctx, pg = pagina(nav, iphone, {"config": dict(DEMO, style="ios"), "ui": ACEPTADO, "plat": telefono}, "apariencia-tel")
        pg.wait_for_timeout(300)
        pg.click("#btnMenu")
        pg.wait_for_timeout(150)
        pg.click('[data-accion="apariencia"]')
        foto(pg, "58-telefono-apariencia-ios", revisar=False)
        ctx.close()
        ctx, pg = pagina(nav, iphone, {"config": dict(DEMO), "ui": ACEPTADO, "plat": telefono}, "menu-tel")
        pg.wait_for_timeout(300)
        pg.click("#btnMenu")
        pg.wait_for_timeout(200)
        verificar(pg.is_visible("#itemNotif"), "teléfono: falta el interruptor de notificación")
        verificar("Picture-in-Picture" in pg.inner_text("#miniSub"), "teléfono: el menú no indica PiP")
        foto(pg, "53-telefono-menu", revisar=False)
        ctx.close()
        ctx, pg = pagina(nav, iphone, {}, "aviso-tel")
        foto(pg, "54-telefono-primer-uso", revisar=False)
        ctx.close()

        # 2.3.2: primer uso en teléfono Android 13+ -> explicación y permiso de notificaciones
        tel34 = dict(telefono, sdk=34, notifPermission="denegado", notifEnabled=False, autoMini=False)
        def primer_uso(mock, nombre):
            ctx, pg = pagina(nav, iphone, mock, nombre)
            pg.wait_for_timeout(200)
            pg.click("#btnAceptar"); pg.wait_for_timeout(200)
            pg.click('#asisFuente [data-fuente="demo"]'); pg.wait_for_timeout(400)
            return ctx, pg
        ctx, pg = primer_uso({"plat": tel34}, "notif-primer-uso")
        verificar(pg.is_visible("#dlgNotif"), "teléfono Android 13+: al terminar el primer uso debe explicar la notificación")
        verificar(pg.evaluate("window.__mockLlamadas").count("finishFirstUse:false") == 1, "primer uso: debe consultar al nativo una vez")
        foto(pg, "61-telefono-primer-uso-notificacion", revisar=False)
        pg.click("#btnNotifSi"); pg.wait_for_timeout(200)
        verificar("finishFirstUse:true" in pg.evaluate("window.__mockLlamadas"), "Continuar debe pedir el permiso")
        verificar(pg.evaluate("JSON.parse(GlucoVistaAndroid.getPlatform()).notifEnabled") is True, "con permiso, la notificación queda activada")
        ctx.close()
        # Rechaza el permiso: queda desactivada, sin insistir, y el menú explica cómo activarla
        ctx, pg = primer_uso({"plat": tel34, "permisoNotif": "rechazar"}, "notif-rechazada")
        pg.click("#btnNotifSi"); pg.wait_for_timeout(400)
        verificar(pg.evaluate("JSON.parse(GlucoVistaAndroid.getPlatform()).notifEnabled") is False, "rechazado: la notificación debe quedar desactivada")
        verificar(not pg.is_visible("#dlgNotif"), "rechazado: no debe insistir")
        pg.evaluate("document.getElementById('toast').hidden = true")
        pg.click("#btnMenu"); pg.wait_for_timeout(200)
        verificar("ajustes del sistema" in pg.inner_text("#notifSub"), "menú: debe explicar cómo activarla tras rechazar: " + pg.inner_text("#notifSub"))
        foto(pg, "62-telefono-menu-notificacion-rechazada", revisar=False)
        pg.click("#itemNotif"); pg.wait_for_timeout(150)
        verificar("openNotificationSettings" in pg.evaluate("window.__mockLlamadas"), "tras rechazar, activarla debe abrir los ajustes del sistema")
        ctx.close()
        # Android 12 o anterior: se activa sin diálogo
        ctx, pg = primer_uso({"plat": dict(telefono, sdk=30, notifEnabled=False, autoMini=False)}, "notif-a12")
        verificar(not pg.is_visible("#dlgNotif") and pg.evaluate("JSON.parse(GlucoVistaAndroid.getPlatform()).notifEnabled") is True,
                  "Android ≤ 12: la notificación se activa al terminar el primer uso, sin diálogo")
        ctx.close()
        # TV: nunca se activa ni se ofrece
        ctx, pg = primer_uso({}, "notif-tv")
        verificar(not pg.is_visible("#dlgNotif") and pg.evaluate("JSON.parse(GlucoVistaAndroid.getPlatform()).notifEnabled") is False, "TV: sin notificación")
        ctx.close()
        # Instalación existente con la notificación ya decidida: no se toca
        ctx, pg = primer_uso({"plat": dict(tel34, notifStored=False)}, "notif-existente")
        verificar(not pg.is_visible("#dlgNotif"), "si ya se configuró la notificación, el primer uso no la cambia")
        ctx.close()
        # Ajustes en teléfono: «Miniatura automática al salir» desactivada por defecto
        ctx, pg = pagina(nav, iphone, {"config": dict(DEMO), "ui": ACEPTADO, "plat": dict(telefono, autoMini=False, notifEnabled=True)}, "ajustes-mini-tel")
        pg.wait_for_timeout(300)
        pg.click("#btnMenu"); pg.wait_for_timeout(200)
        verificar("ahora" in pg.inner_text("#itemMini").lower(), "menú: «Modo miniatura ahora»")
        verificar("Notificación con la glucosa" in pg.inner_text("#itemNotif"), "menú: «Notificación con la glucosa»")
        pg.click('[data-accion="ajustes"]'); pg.wait_for_timeout(300)
        verificar(pg.is_visible("#ajAutoMini") and pg.get_attribute("#ajAutoMini", "aria-checked") == "false", "teléfono: miniatura automática desactivada por defecto")
        pg.evaluate("document.getElementById('ajAutoMini').scrollIntoView({block: 'center'})")
        foto(pg, "63-telefono-ajustes-miniatura-automatica", revisar=False)
        pg.click("#ajAutoMini"); pg.click("#btnGuardar"); pg.wait_for_timeout(300)
        verificar("autoMini:true" in pg.evaluate("window.__mockLlamadas"), "guardar debe enviar autoMini")
        ctx.close()
        ctx, pg = pagina(nav, TV, {"config": dict(DEMO), "ui": ACEPTADO}, "ajustes-mini-tv")
        pg.wait_for_timeout(300)
        pg.keyboard.press("Enter"); pg.wait_for_timeout(150)
        pg.click('[data-accion="ajustes"]'); pg.wait_for_timeout(300)
        verificar(pg.get_attribute("#ajAutoMini", "aria-checked") == "true", "TV: miniatura automática activada por defecto")
        pg.evaluate("document.getElementById('ajAutoMini').scrollIntoView({block: 'center'})")
        foto(pg, "64-tv-ajustes-miniatura-automatica", revisar=False)
        ctx.close()

        # 2.4.0: actualizaciones desde GitHub Releases
        ctx, pg = pagina(nav, TV, {"config": dict(DEMO), "ui": ACEPTADO, "act": "privado"}, "act-privado")
        pg.wait_for_timeout(400)
        verificar(not pg.is_visible("#chipAct"), "repo privado: la búsqueda automática no debe mostrar nada")
        verificar("checkUpdate:false" in pg.evaluate("window.__mockLlamadas"), "al abrir debe consultar (automática)")
        pg.keyboard.press("Enter"); pg.wait_for_timeout(150)
        pg.click('[data-accion="ajustes"]'); pg.wait_for_timeout(300)
        verificar(pg.is_visible("#ajAct") and "on" in pg.get_attribute('#segAct [data-act="auto"]', "class"), "Ajustes: actualizaciones en Automático por defecto")
        pg.evaluate("document.getElementById('ajAct').scrollIntoView({block: 'center'})")
        foto(pg, "65-ajustes-actualizaciones", revisar=False)
        pg.click('#segAct [data-act="manual"]')
        pg.click("#btnBuscarAct"); pg.wait_for_timeout(400)
        verificar("estarán disponibles cuando el proyecto se publique" in pg.inner_text("#actEstado"), "manual con repo privado: mensaje claro")
        foto(pg, "66-actualizaciones-repo-privado", revisar=False)
        ctx.close()
        for disp, nombre in [(TV, "67-tv-version-disponible"), (iphone, "68-telefono-version-disponible")]:
            plat = {} if disp is TV else dict(telefono, autoMini=False, notifEnabled=True)
            ctx, pg = pagina(nav, disp, {"config": dict(DEMO), "ui": ACEPTADO, "act": "nueva", "plat": plat}, nombre)
            pg.wait_for_timeout(500)
            verificar(pg.is_visible("#chipAct") and "2.5.1" in pg.inner_text("#chipAct"), f"{nombre}: falta el aviso de versión disponible")
            verificar(pg.evaluate("document.activeElement.id") != "chipAct", "el aviso no debe robar el foco")
            foto(pg, nombre + "-aviso", revisar=False)
            if disp is TV:
                pg.keyboard.press("ArrowUp"); pg.wait_for_timeout(80)   # ▲ lleva al menú (▼ abre las pestañas)
                for _ in range(6):
                    if pg.evaluate("document.activeElement.id") == "chipAct": break
                    pg.keyboard.press("ArrowDown"); pg.wait_for_timeout(80)
                verificar(pg.evaluate("document.activeElement.id") == "chipAct", "TV: el aviso debe ser enfocable con el control remoto")
                pg.keyboard.press("Enter")
            else:
                pg.click("#chipAct")
            pg.wait_for_timeout(300)
            verificar(pg.is_visible("#dlgAct") and pg.is_visible("#btnActInstalar") and "2.5.1" in pg.inner_text("#actEstado"), f"{nombre}: diálogo de versión disponible")
            verificar(not any(c.startswith("downloadUpdate") for c in pg.evaluate("window.__mockLlamadas")), "nunca descargar sin que el usuario lo pida")
            foto(pg, nombre, revisar=False)
            ctx.close()
        # Progreso de la descarga y cancelar
        ctx, pg = pagina(nav, TV, {"config": dict(DEMO), "ui": ACEPTADO, "act": "nueva", "actDescarga": "progreso"}, "act-progreso")
        pg.wait_for_timeout(400)
        pg.keyboard.press("Enter"); pg.wait_for_timeout(150)
        pg.click('[data-accion="actualizaciones"]'); pg.wait_for_timeout(250)
        pg.click("#btnActInstalar"); pg.wait_for_timeout(400)
        verificar(pg.is_visible("#actProg") and "42 %" in pg.inner_text("#actProgTxt") and pg.is_visible("#btnActCancelar"), "progreso visible con 42 % y botón cancelar")
        foto(pg, "69-actualizacion-progreso", revisar=False)
        pg.click("#btnActCancelar"); pg.wait_for_timeout(200)
        verificar("cancelada" in pg.inner_text("#actEstado"), "cancelar la descarga")
        ctx.close()
        # Falta el permiso de instalar (TV sin el ajuste: alternativa por ADB)
        ctx, pg = pagina(nav, TV, {"config": dict(DEMO), "ui": ACEPTADO, "act": "nueva", "actDescarga": "permiso", "plat": {"sdk": 30}}, "act-permiso")
        pg.wait_for_timeout(400)
        pg.keyboard.press("Enter"); pg.wait_for_timeout(150)
        pg.click('[data-accion="actualizaciones"]'); pg.wait_for_timeout(250)
        pg.click("#btnActInstalar"); pg.wait_for_timeout(600)
        verificar(pg.is_visible("#actPermiso") and pg.is_visible("#btnActPermiso"), "debe explicar el permiso de instalar")
        pg.click("#btnActPermiso"); pg.wait_for_timeout(150)
        verificar(pg.is_visible("#actAdb") and "adb install -r" in pg.inner_text("#actAdb"), "TV sin el ajuste: alternativa por ADB")
        foto(pg, "70-actualizacion-permiso-tv", revisar=False)
        pg.click("#btnActInstalar"); pg.wait_for_timeout(200)
        verificar("installUpdate" in pg.evaluate("window.__mockLlamadas"), "Instalar tras el permiso")
        ctx.close()
        # Una alerta activa oculta el aviso
        ctx, pg = pagina(nav, TV, {"config": dict(DEMO, demoScenario="urgbaja"), "ui": ACEPTADO, "act": "nueva",
                                   "alerta": {"activa": "ub", "nombre": "Urgente baja", "mensaje": "49 mg/dL", "color": "ub"}}, "act-alerta")
        pg.wait_for_timeout(600)
        verificar(pg.is_visible("#alerta") and not pg.is_visible("#chipAct"), "con una alerta activa no se muestra el aviso de versión")
        ctx.close()

        # 7b) Datos extra (2.5.1): delta, IOB/COB/bomba (Nightscout) y día del sensor (LibreLinkUp)
        NSC = dict(DEMO, source="ns", nsUrl="https://ns.ejemplo.cl")
        ctx, pg = pagina(nav, TV, {"config": NSC, "ui": ACEPTADO,
                                   "extra": {"iob": 1.35, "cob": 22, "reservoir": 84.5, "pumpBattery": 40, "bombaHace": 120}}, "datos-bomba")
        pg.wait_for_timeout(400)
        verificar(pg.inner_text("#chipIob") == "IOB 1,35 U" and pg.inner_text("#chipCob") == "COB 22 g", "chips de IOB y COB")
        verificar("Reservorio 85 U" in pg.inner_text("#chipBomba") and "40 %" in pg.inner_text("#chipBomba"), "chip de la bomba")
        verificar(pg.evaluate("/^ · [+\u2212\u00B1]\\d/.test(document.getElementById('delta').textContent)"), "delta junto a la tendencia")
        foto(pg, "38-datos-bomba", revisar=False)
        ctx.close()
        ctx, pg = pagina(nav, TV, {"config": NSC, "ui": ACEPTADO,
                                   "extra": {"iob": 1.35, "cob": 22, "reservoir": 84.5, "pumpBattery": 40, "bombaHace": 3600}}, "datos-bomba-vieja")
        pg.wait_for_timeout(400)
        verificar(not pg.is_visible("#chipIob") and not pg.is_visible("#chipBomba"), "un estado de la bomba de hace 1 h no se muestra")
        ctx.close()
        ctx, pg = pagina(nav, TV, {"config": NSC, "ui": ACEPTADO, "extra": {"reservoir": 12, "bombaHace": 60}}, "datos-bomba-baja")
        pg.wait_for_timeout(400)
        verificar("chip-aviso" in pg.get_attribute("#chipBomba", "class"), "reservorio bajo resaltado")
        ctx.close()
        ctx, pg = pagina(nav, TV, {"config": dict(DEMO, source="llu", lluEmail="a@b.cl"), "ui": ACEPTADO,
                                   "extra": {"sensorHace": 13 * 86400 + 3600}}, "datos-sensor")
        pg.wait_for_timeout(400)
        verificar(pg.inner_text("#chipSensor").startswith("Sensor día 14") and "chip-aviso" in pg.get_attribute("#chipSensor", "class"), "sensor día 14 con aviso")
        ctx.close()
        ctx, pg = pagina(nav, TV, {"config": DEMO, "ui": ACEPTADO}, "datos-sin")
        pg.wait_for_timeout(400)
        verificar(not any(pg.is_visible(x) for x in ("#chipIob", "#chipCob", "#chipBomba", "#chipSensor")), "sin datos extra no aparecen chips vacíos")
        verificar(not pg.is_visible("#tiles") or not pg.is_visible(".tile"), "las tarjetas de Brisa no se ven en otros estilos")
        ctx.close()

        # 7c) Brisa: los datos van en tarjetas, el delta bajo la flecha y las horas en la tarjeta del gráfico
        for disp, nombre in ((TV, "tv"), (TEL, "telefono")):
            ctx, pg = pagina(nav, disp, {"config": dict(NSC, style="brisa"), "ui": ACEPTADO,
                                         "extra": {"iob": 1.35, "cob": 22, "reservoir": 12, "pumpBattery": 40, "bombaHace": 120,
                                                   "sensorHace": 13 * 86400 + 3600}}, "brisa-tarjetas-" + nombre)
            pg.wait_for_timeout(400)
            verificar(pg.inner_text("#tIob").replace("\n", " ") == "IOB 1,35 U", f"{nombre}: tarjeta de IOB ({pg.inner_text('#tIob')!r})")
            verificar("85" not in pg.inner_text("#tBomba") and "12" in pg.inner_text("#tBomba") and "tile-aviso" in pg.get_attribute("#tBomba", "class"), f"{nombre}: tarjeta de bomba con aviso")
            verificar("14" in pg.inner_text("#tSensor") and "tile-aviso" in pg.get_attribute("#tSensor", "class"), f"{nombre}: tarjeta del sensor día 14")
            verificar(not pg.is_visible("#chipIob"), f"{nombre}: en Brisa los datos no se repiten como chips")
            verificar(pg.is_visible("#deltaNum") and not pg.is_visible("#delta"), f"{nombre}: el delta va bajo la flecha")
            # ninguna tarjeta corta su valor
            cortes = pg.evaluate("[].filter.call(document.querySelectorAll('.tile:not(.tile-vacia) .tile-val'), function (e) { return e.scrollWidth > e.clientWidth + 1; }).length")
            verificar(cortes == 0, f"{nombre}: {cortes} tarjeta(s) cortan su valor")
            foto(pg, "39-brisa-tarjetas-" + nombre, revisar=False)
            if nombre == "telefono":
                pg.click('#segSpark [data-sh="6"]')
                pg.wait_for_timeout(300)
                verificar(not pg.is_visible("#dlgGrafico"), "el selector de horas no debe abrir el gráfico grande")
                verificar(pg.inner_text("#sparkTit") == "Últimas 6 horas" and pg.evaluate("GlucoVistaAndroid.uiGet('horasGrafico')") == "6", "el selector de horas de la tarjeta no cambia ni guarda")
            ctx.close()

        # 7d) Vistas nuevas: resumen del día, noche, sensor y bomba, familia y velador
        EXTRA = {"iob": 1.35, "cob": 22, "reservoir": 84.5, "pumpBattery": 40, "bombaHace": 120, "sensorHace": 13 * 86400 + 3600}
        for disp, nombre in ((TV, "tv"), (TEL, "telefono")):
            # A las 17:00 de hoy: la noche ya terminó y su baja (04:10) queda fuera de las 12 h de la lectura simulada
            ocho = datetime.datetime.now().replace(hour=17, minute=0, second=0, microsecond=0)
            ctx, pg = pagina(nav, disp, {"config": dict(NSC, style="brisa"), "ui": ACEPTADO, "extra": EXTRA, "historial": "encendido"}, "vistas-" + nombre, ocho)
            pg.evaluate("GV.openMenu()"); pg.wait_for_timeout(200)
            pg.click('[data-accion="dia"]'); pg.wait_for_timeout(300)
            verificar("% " in pg.inner_text("#diaCuerpo") or "%\n" in pg.inner_text("#diaCuerpo") or " %" in pg.inner_text("#diaCuerpo"), f"{nombre}: resumen del día sin tiempo en rango")
            verificar(pg.evaluate("document.querySelectorAll('#diaCuerpo .d-barras i:not(.d-hueco)').length") >= 12, f"{nombre}: resumen del día sin barras por hora")
            foto(pg, "39b-resumen-dia-" + nombre)
            pg.evaluate("GV.back()"); pg.wait_for_timeout(200)
            pg.evaluate("GV.openMenu()"); pg.wait_for_timeout(200)
            pg.click('[data-accion="noche"]'); pg.wait_for_timeout(300)
            verificar(pg.inner_text("#tNoche").startswith("Abuela tuvo una baja"), f"{nombre}: la noche no detectó la baja ({pg.inner_text('#tNoche')!r})")
            verificar("Baja a " in pg.inner_text("#nocheCuerpo"), f"{nombre}: la noche no lista la baja")
            verificar(pg.evaluate("document.querySelectorAll('#nocheGraf path').length") == 1, f"{nombre}: la noche sin gráfico")
            verificar(pg.evaluate("(function(){var d=document.getElementById('dlgNoche');return d.scrollHeight<=d.clientHeight+2;})()"), f"{nombre}: la noche no cabe en la pantalla")
            foto(pg, "39c-como-fue-la-noche-" + nombre)
            pg.evaluate("GV.back()"); pg.wait_for_timeout(200)
            pg.evaluate("GV.openMenu()"); pg.wait_for_timeout(200)
            pg.click('[data-accion="sensor"]'); pg.wait_for_timeout(300)
            txt = pg.inner_text("#sensorCuerpo")
            verificar("día 14" in txt.lower() and "Vence" in txt, f"{nombre}: sensor sin día ni vencimiento")
            verificar("U/día" in txt and "alcanza hasta" in txt, f"{nombre}: reservorio sin estimación de consumo")
            verificar("40" in txt and "Sin apuro" in txt, f"{nombre}: batería de la bomba")
            foto(pg, "39d-sensor-y-bomba-" + nombre)
            pg.click('#sensorCuerpo [data-sd="15"]'); pg.wait_for_timeout(200)
            verificar("de 15" in pg.inner_text("#sensorCuerpo") and pg.evaluate("GlucoVistaAndroid.uiGet('sensorDias')") == "15", f"{nombre}: duración del sensor no cambia ni se guarda")
            ctx.close()

        # Sin historial ni bomba: mensajes claros, sin errores
        ctx, pg = pagina(nav, TV, {"config": DEMO, "ui": ACEPTADO, "historial": "vacio"}, "vistas-sin-datos")
        pg.evaluate("GV.openMenu()"); pg.wait_for_timeout(200)
        pg.click('[data-accion="sensor"]'); pg.wait_for_timeout(300)
        verificar("Sin datos del sensor" in pg.inner_text("#sensorCuerpo") and "Sin datos de la bomba" in pg.inner_text("#sensorCuerpo"), "sensor y bomba sin datos: falta el aviso")
        ctx.close()

        # Familia: personas de LibreLinkUp, agregar y quitar un Nightscout, elegir la principal; nombres escapados
        ctx, pg = pagina(nav, TEL, {"config": dict(DEMO, source="llu", lluEmail="a@b.cl", lluPassword="x", style="brisa"), "ui": ACEPTADO}, "familia")
        pg.evaluate("GV.openMenu()"); pg.wait_for_timeout(200)
        pg.click('[data-accion="familia"]'); pg.wait_for_timeout(400)
        verificar(pg.evaluate("document.querySelectorAll('.f-card').length") == 2, "familia: deberían verse 2 personas de LibreLinkUp")
        pg.click("#btnFamAgregar"); pg.wait_for_timeout(300)
        pg.click("#btnFamGuardar"); pg.wait_for_timeout(200)
        verificar(pg.is_visible("#famError"), "familia: sin nombre debe mostrar el error")
        XSS = '<img src=x onerror="window.__xss=1">Rosa'
        pg.fill("#famNombre", XSS); pg.fill("#famUrl", "rosa.ejemplo.cl"); pg.fill("#famToken", "tok")
        pg.click("#btnFamGuardar"); pg.wait_for_timeout(500)
        verificar(pg.evaluate("document.querySelectorAll('.f-card').length") == 3, "familia: la persona agregada no aparece")
        verificar(pg.evaluate("document.querySelectorAll('#famLista img').length") == 0 and not pg.evaluate("window.__xss"), "familia: el nombre no se escapó")
        foto(pg, "39e-familia-telefono")
        pg.click('[data-fam-quitar="0"]'); pg.wait_for_timeout(400)
        verificar(pg.evaluate("document.querySelectorAll('.f-card').length") == 2, "familia: quitar no funciona")
        pg.click('[data-fam="bbbb-2"]'); pg.wait_for_timeout(300)
        verificar("chooseFamily:bbbb-2" in pg.evaluate("window.__mockLlamadas"), "familia: tocar otra persona no la elige")
        verificar(not pg.is_visible("#dlgFamilia"), "familia: al elegir vuelve a la pantalla principal")
        ctx.close()

        # Historial guardado: apagado por defecto, entrada propia en el menú, se enciende y se borra ahí
        ctx, pg = pagina(nav, TV, {"config": NSC, "ui": ACEPTADO}, "historial")
        pg.evaluate("GV.openMenu()"); pg.wait_for_timeout(200)
        verificar("Apagado" in pg.inner_text("#histSub"), "historial: el menú debe decir que viene apagado")
        pg.click('[data-accion="dia"]'); pg.wait_for_timeout(300)
        verificar(pg.is_visible('[data-hist-on]'), "historial apagado: el resumen debe ofrecer encenderlo")
        pg.evaluate("GV.back()"); pg.wait_for_timeout(200)
        pg.evaluate("GV.openMenu()"); pg.wait_for_timeout(200)
        pg.click('[data-accion="historial"]'); pg.wait_for_timeout(300)
        verificar(pg.get_attribute("#ajHist", "aria-checked") == "false", "historial: debe venir apagado")
        pg.click("#ajHist"); pg.wait_for_timeout(200)
        verificar("historial:true" in pg.evaluate("window.__mockLlamadas.join(',')").lower(), "historial: encender no llega al equipo")
        pg.click("#btnBorrarHist"); pg.click("#btnBorrarHist"); pg.wait_for_timeout(200)
        verificar("borrarHistorial" in pg.evaluate("window.__mockLlamadas"), "historial: borrar no llega al equipo (doble pulsación)")
        foto(pg, "39h-historial-guardado")
        ctx.close()

        # Control remoto en la pantalla principal (Brisa): llegar a las horas del gráfico y recorrerlas
        ctx, pg = pagina(nav, TV, {"config": dict(NSC, style="brisa"), "ui": ACEPTADO}, "remoto-horas")
        pg.keyboard.press("ArrowUp"); pg.wait_for_timeout(120)     # ▲ lleva al menú (▼ abre las pestañas)
        pg.keyboard.press("ArrowDown"); pg.wait_for_timeout(120)
        h1 = pg.evaluate("document.activeElement.getAttribute('data-sh')")
        pg.keyboard.press("ArrowLeft"); pg.wait_for_timeout(120)
        h2 = pg.evaluate("document.activeElement.getAttribute('data-sh')")
        pg.keyboard.press("ArrowLeft"); pg.wait_for_timeout(120)
        h3 = pg.evaluate("document.activeElement.getAttribute('data-sh')")
        verificar(h1 and h2 and h3 and len({h1, h2, h3}) == 3, f"remoto: no se recorren las horas del gráfico ({h1}, {h2}, {h3})")
        pg.evaluate("document.activeElement.dispatchEvent(new KeyboardEvent('keydown', {keyCode: 23, which: 23, bubbles: true}))"); pg.wait_for_timeout(300)
        verificar(pg.evaluate("document.querySelector('#segSpark .sh.on') && document.querySelector('#segSpark .sh.on').getAttribute('data-sh')") == h3,
                  "remoto: el botón central no elige las horas del gráfico")
        pg.keyboard.press("ArrowRight"); pg.wait_for_timeout(120)
        verificar(pg.evaluate("document.activeElement.getAttribute('data-sh')") == h2, "remoto: no se vuelve a la derecha entre las horas")
        pg.keyboard.press("ArrowUp"); pg.wait_for_timeout(120)
        verificar(pg.evaluate("document.activeElement.id") == "btnMenu", "remoto: hacia arriba debe volver al menú")
        ctx.close()

        # Novedades con el control remoto: el botón central cierra con «Entendido»
        ctx, pg = pagina(nav, TV, {"config": NSC, "ui": {"avisoAceptado": "2.4.1"}}, "novedades-remoto")
        verificar(pg.evaluate("document.activeElement.textContent.trim()") == "Entendido", "novedades: el foco no queda en «Entendido»")
        pg.evaluate("document.activeElement.dispatchEvent(new KeyboardEvent('keydown', {keyCode: 23, which: 23, bubbles: true}))"); pg.wait_for_timeout(300)
        verificar(not pg.is_visible("#dlgNovedades"), "novedades: el botón central no cierra")
        ctx.close()

        # Novedades: al abrir la app actualizada se muestran una vez; en una instalación nueva no
        ctx, pg = pagina(nav, TV, {"config": NSC, "ui": {"avisoAceptado": "2.4.1"}}, "novedades")
        verificar(pg.is_visible("#dlgNovedades") and VERSION_UI in pg.inner_text("#tNovedades"), "novedades: no aparecen al actualizar")
        verificar(pg.evaluate("document.querySelectorAll('#novLista li').length") >= 4, "novedades: lista vacía")
        foto(pg, "39i-novedades")
        pg.evaluate("GV.back()"); pg.wait_for_timeout(300)
        verificar(pg.evaluate("GlucoVistaAndroid.uiGet('novedadesVistas')") == VERSION_UI, "novedades: no quedan marcadas como vistas")
        ctx.close()
        ctx, pg = pagina(nav, TV, {"config": NSC, "ui": {}}, "novedades-nueva")
        pg.click("#btnAceptar"); pg.wait_for_timeout(300)
        verificar(pg.evaluate("GlucoVistaAndroid.uiGet('novedadesVistas')") == VERSION_UI and not pg.is_visible("#dlgNovedades"), "novedades: una instalación nueva no debe verlas")
        ctx.close()

        # Velador: se entra desde el menú, se ve el número, se sale con cualquier tecla y se recuerda
        ctx, pg = pagina(nav, TV, {"config": NSC, "ui": ACEPTADO}, "velador")
        pg.evaluate("GV.openMenu()"); pg.wait_for_timeout(200)
        pg.click('[data-accion="velador"]'); pg.wait_for_timeout(400)
        verificar(pg.is_visible("#velador") and pg.inner_text("#velValor") == pg.inner_text("#valor"), "velador: no muestra el número")
        verificar(pg.evaluate("GlucoVistaAndroid.uiGet('velador')") == "1", "velador: no se recuerda")
        foto(pg, "39f-velador-tv", revisar=False)
        pg.keyboard.press("Enter"); pg.wait_for_timeout(300)
        verificar(not pg.is_visible("#velador") and not pg.is_visible("#dlgMenu"), "velador: OK debe salir sin abrir el menú")
        verificar(pg.evaluate("GlucoVistaAndroid.uiGet('velador')") is None, "velador: al salir se olvida")
        ctx.close()
        ctx, pg = pagina(nav, TV, {"config": dict(NSC), "ui": dict(ACEPTADO, velador="1"), "escenario": "baja"}, "velador-baja")
        pg.wait_for_timeout(300)
        verificar(pg.is_visible("#velador") and "vel-alerta" in pg.get_attribute("#velador", "class"), "velador: con baja debe encenderse en naranja (y volver tras reabrir)")
        foto(pg, "39g-velador-baja-tv", revisar=False)
        verificar(pg.evaluate("GV.back()") and not pg.is_visible("#velador"), "velador: Atrás debe salir")
        ctx.close()

        # 8) Regresión de seguridad en la interfaz (PoC ui_nan.py y ui_xss.py de la revisión)
        P = '"\'><img src=x onerror="window.__xss=(window.__xss||0)+1"><svg onload="window.__xss=(window.__xss||0)+1">'
        ctx, pg = pagina(nav, TV, {"config": dict(DEMO, source="ns", nsUrl="https://ns.ejemplo.cl"), "ui": ACEPTADO,
                                   "lecturaFija": {"ok": True, "mgdl": 0, "trend": 0, "arrow": "→", "dt": 0, "history": []}}, "seg-nan")
        pg.wait_for_timeout(500)
        est = pg.evaluate("document.body.getAttribute('data-estado')")
        verificar(est not in ("ub", "b", "ok", "a", "ua"), f"H-04: una lectura 0/NaN se muestra como rango {est}")
        verificar("URGENTE" not in pg.inner_text("#rango").upper() if pg.query_selector("#rango") else True, "H-04: aparece URGENTE BAJA con un 0")
        foto(pg, "97-seguridad-lectura-invalida", revisar=False)
        ctx.close()
        xss_errores = []
        ctx = nav.new_context(**TV)
        pg = ctx.new_page()
        pg.on("pageerror", lambda e: xss_errores.append(str(e)))
        cfg_xss = dict(DEMO, palette="personalizada", customColors="#FF4D6A," + P + ",#3DDC97,#FFD84D,#C48BFF", patientName=P)
        pg.add_init_script(script="window.__GV_MOCK = " + json.dumps({"config": cfg_xss, "ui": ACEPTADO}) + ";")
        pg.add_init_script(path=str(MOCK))
        pg.goto(WEB)
        pg.wait_for_timeout(500)
        verificar(pg.query_selector('meta[http-equiv="Content-Security-Policy"]') is not None, "I-01: falta la CSP")
        pg.evaluate("GV.openMenu()"); pg.wait_for_timeout(200)
        pg.click('[data-accion="apariencia"]'); pg.wait_for_timeout(400)
        pg.evaluate("var b=document.querySelector('[data-paleta=\"personalizada\"]'); if (b) b.click();"); pg.wait_for_timeout(300)
        verificar(pg.evaluate("document.querySelectorAll('img[onerror],svg[onload]').length") == 0, "H-09: se inyectó HTML desde customColors")
        verificar(pg.evaluate("window.__xss||0") == 0, "H-09: se ejecutó código inyectado")
        # Con la CSP, aunque alguien lograra insertar HTML, los manejadores en línea no se ejecutan
        pg.evaluate("var d=document.createElement('div'); d.innerHTML='<img src=x onerror=\"window.__xss=99\">'; document.body.appendChild(d);")
        pg.wait_for_timeout(300)
        verificar(pg.evaluate("window.__xss||0") == 0, "I-01: la CSP no bloqueó un manejador en línea")
        ctx.close()
        # Ajustes: aviso de http:// y «Olvidar cuenta»
        ctx, pg = pagina(nav, TV, {"config": dict(DEMO, source="ns", nsUrl="https://ns.ejemplo.cl", nsToken="tok"), "ui": ACEPTADO}, "seg-ajustes")
        pg.wait_for_timeout(300)
        pg.evaluate("GV.openMenu()"); pg.wait_for_timeout(200)
        pg.click('[data-accion="ajustes"]'); pg.wait_for_timeout(400)
        verificar(pg.get_attribute('[data-k="nsToken"]', "type") == "password", "H-03/H-11: el token debe ser un campo de contraseña")
        verificar(pg.get_attribute('[data-k="nsToken"]', "placeholder") == "(sin cambios)", "token guardado: «(sin cambios)»")
        pg.fill('[data-k="nsUrl"]', "http://ns.ejemplo.cl")
        pg.wait_for_timeout(100)
        verificar(pg.is_visible("#ajCampos .aviso-http"), "H-14: falta el aviso de http://")
        foto(pg, "98-ajustes-aviso-http-olvidar", revisar=False)
        pg.fill('[data-k="nsUrl"]', "https://ns.ejemplo.cl")
        verificar(not pg.is_visible("#ajCampos .aviso-http"), "H-14: el aviso sigue con https://")
        verificar(pg.is_visible("#btnOlvidar"), "H-11: falta «Olvidar cuenta»")
        pg.click("#btnOlvidar"); pg.wait_for_timeout(100)
        verificar("otra vez" in pg.inner_text("#btnOlvidar"), "Olvidar cuenta: debe pedir confirmación")
        pg.click("#btnOlvidar"); pg.wait_for_timeout(500)
        verificar("forgetAccount" in pg.evaluate("window.__mockLlamadas"), "Olvidar cuenta: no llamó al nativo")
        verificar(pg.is_visible("#dlgAsistente"), "Olvidar cuenta: debe volver al asistente")
        ctx.close()
        verificar(not xss_errores, "seguridad: errores JS " + "; ".join(xss_errores))

        # 7) Navegador sin puente: aviso "versión web próximamente"
        ctx = nav.new_context(**TV)
        pg = ctx.new_page()
        pg.on("pageerror", lambda e: errores_js.append(f"sin-puente: {e}"))
        pg.goto(WEB)
        pg.wait_for_timeout(400)
        verificar(pg.is_visible("#dlgSinWeb"), "sin puente: falta el aviso de versión web próximamente")
        foto(pg, "60-navegador-sin-app", revisar=False)
        ctx.close()
        nav.close()

    errores = [e for e in errores_js if "manifest" not in e.lower()]
    print()
    for e in errores:
        print("ERROR JS:", e)
    for pr in problemas:
        print("PROBLEMA:", pr)
    print(f"\n{len(list(SALIDA.glob('*.png')))} capturas en {SALIDA}; {len(problemas)} problemas; {len(errores)} errores JS")
    sys.exit(1 if problemas or errores else 0)


if __name__ == "__main__":
    main()
