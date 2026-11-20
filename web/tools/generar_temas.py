#!/usr/bin/env python3
"""Genera web/temas.css: un esquema de color Material You (tema oscuro) por estado.

Cada rango tiene un color semilla (los mismos de Ranges.java). Desde la semilla se derivan
los roles de Material 3 (primary, primaryContainer, surface..., outline) por TONO, igual
que el color dinámico de Android: tono = L* de CIELAB, conservando matiz y croma (el croma
se reduce si el color sale de sRGB). Mismo algoritmo que Tonal.java (ventana flotante).

No usa variables CSS (el WebView de Android 5 es Chromium 37): se emiten reglas estáticas
por clase de tema (body.t-ok, body.t-b, ...). También verifica el contraste AA de los pares
de texto/fondo y escribe un archivo de control para las pruebas de Java.

Uso: python3 web/tools/generar_temas.py
"""
import json
import math
import pathlib
import sys

RAIZ = pathlib.Path(__file__).resolve().parents[2]
SALIDA = RAIZ / "web" / "temas.css"
CONTROL = RAIZ / "android" / "tests" / "fixtures" / "tonos.json"

SEMILLAS = {          # deben coincidir con Ranges.COLORS
    "ub": 0xFF4D6A,   # urgente baja: rojo
    "b": 0xFF9F45,    # baja: ámbar/naranja
    "ok": 0x3DDC97,   # en rango: verde menta
    "a": 0xFFD84D,    # alta: amarillo
    "ua": 0xC48BFF,   # urgente alta: violeta
    "viejo": 0x8C95A8,  # sin datos recientes: neutro
}

# rol -> (tono, croma máximo). En "viejo" todo el croma se limita a 4 (gris neutro).
ROLES = {
    "primary": (80, 70), "onPrimary": (20, 70),
    "primaryContainer": (30, 70), "onPrimaryContainer": (92, 70),
    "secondary": (80, 22), "secondaryContainer": (30, 20), "onSecondaryContainer": (90, 20),
    "surface": (6, 6), "surfaceContainerLow": (10, 6), "surfaceContainer": (12, 6),
    "surfaceContainerHigh": (17, 6), "surfaceContainerHighest": (22, 6),
    "onSurface": (90, 4), "onSurfaceVariant": (80, 8),
    "outline": (60, 8), "outlineVariant": (30, 8),
    "inverseSurface": (90, 4), "inverseOnSurface": (20, 4),
    "primaryDim": (70, 60),
}

# Pares texto/fondo que deben cumplir contraste (WCAG AA = 4,5; el valor gigante, 7).
CONTRASTES = [
    ("onPrimaryContainer", "primaryContainer", 7.0),
    ("onSurface", "surface", 7.0),
    ("onSurfaceVariant", "surfaceContainer", 4.5),
    ("onSurfaceVariant", "surfaceContainerHigh", 4.5),
    ("onPrimary", "primary", 4.5),
    ("onSecondaryContainer", "secondaryContainer", 4.5),
    ("inverseOnSurface", "inverseSurface", 4.5),
    ("primary", "surfaceContainerHigh", 4.5),
]


# ----------------------------------------------------------------------------- color
def lin(v):
    return v / 12.92 if v <= 0.04045 else ((v + 0.055) / 1.055) ** 2.4


def gam(v):
    return v * 12.92 if v <= 0.0031308 else 1.055 * v ** (1 / 2.4) - 0.055


def f(t):
    return t ** (1 / 3) if t > 216 / 24389 else (24389 / 27 * t + 16) / 116


def finv(t):
    t3 = t * t * t
    return t3 if t3 > 216 / 24389 else (116 * t - 16) / (24389 / 27)


def lch(rgb):
    r, g, b = (lin(((rgb >> s) & 255) / 255) for s in (16, 8, 0))
    x = (0.4124564 * r + 0.3575761 * g + 0.1804375 * b) / 0.95047
    y = 0.2126729 * r + 0.7151522 * g + 0.0721750 * b
    z = (0.0193339 * r + 0.1191920 * g + 0.9503041 * b) / 1.08883
    fx, fy, fz = f(x), f(y), f(z)
    L, A, B = 116 * fy - 16, 500 * (fx - fy), 200 * (fy - fz)
    h = math.degrees(math.atan2(B, A)) % 360
    return L, math.hypot(A, B), h


def rgb_lineal(L, C, h):
    a, b = C * math.cos(math.radians(h)), C * math.sin(math.radians(h))
    fy = (L + 16) / 116
    fx, fz = fy + a / 500, fy - b / 200
    x, y, z = finv(fx) * 0.95047, finv(fy), finv(fz) * 1.08883
    return (3.2404542 * x - 1.5371385 * y - 0.4985314 * z,
            -0.9692660 * x + 1.8760108 * y + 0.0415560 * z,
            0.0556434 * x - 0.2040259 * y + 1.0572252 * z)


def en_gama(L, C, h):
    return all(-0.0001 <= v <= 1.0001 for v in rgb_lineal(L, C, h))


def a_rgb(L, C, h):
    out = 0
    for i, v in enumerate(rgb_lineal(L, C, h)):
        n = round(gam(max(0.0, min(1.0, v))) * 255)
        out |= max(0, min(255, n)) << (16 - 8 * i)
    return out


def desde_lch(L, C, h):
    if en_gama(L, C, h):
        return a_rgb(L, C, h)
    lo, hi, ok = 0.0, C, a_rgb(L, 0, h)
    for _ in range(24):
        mid = (lo + hi) / 2
        if en_gama(L, mid, h):
            lo, ok = mid, a_rgb(L, mid, h)
        else:
            hi = mid
    return ok


def tono(semilla, t, croma_max):
    _, c, h = lch(semilla)
    return desde_lch(t, min(c, croma_max), h)


def lum(rgb):
    r, g, b = (lin(((rgb >> s) & 255) / 255) for s in (16, 8, 0))
    return 0.2126 * r + 0.7152 * g + 0.0722 * b


def contraste(a, b):
    la, lb = lum(a), lum(b)
    return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)


def hx(c):
    return "#%06X" % c


def esquema(clave):
    s = SEMILLAS[clave]
    return {rol: tono(s, t, 4 if clave == "viejo" else c) for rol, (t, c) in ROLES.items()}


# ----------------------------------------------------------------------------- reglas
# (selector relativo al tema, propiedad, rol)  —  "body" se refiere al propio <body>
REGLAS = [
    ("body", "background-color", "surface"), ("body", "color", "onSurface"),
    (".appbar", "color", "onSurface"),
    (".icon-btn", "background-color", "surfaceContainerHigh"), (".icon-btn", "color", "onSurface"),
    (".hero", "background-color", "primaryContainer"), (".hero", "color", "onPrimaryContainer"),
    (".tachado", "background-color", "onSurfaceVariant"),
    (".chip-rango", "background-color", "primary"), (".chip-rango", "color", "onPrimary"),
    (".chip-tonal", "background-color", "secondaryContainer"), (".chip-tonal", "color", "onSecondaryContainer"),
    (".chip-outline", "border-color", "outline"), (".chip-outline", "color", "onSurfaceVariant"),
    (".card", "background-color", "surfaceContainer"),
    (".card-tit", "color", "onSurfaceVariant"),
    (".spark-curva", "stroke", "primary"), (".spark-banda", "fill", "surfaceContainerHighest"),
    (".gauge-marca", "fill", "onSurface"), (".gauge-marca", "stroke", "surfaceContainer"),
    (".gauge-et", "fill", "onSurfaceVariant"), (".gauge-valor", "fill", "onSurface"),
    (".viejo-banner", "background-color", "inverseSurface"), (".viejo-banner", "color", "inverseOnSurface"),
    (".capa", "background-color", None),
    (".dialogo", "background-color", "surfaceContainerHigh"), (".dialogo", "color", "onSurface"),
    (".asa", "background-color", "outline"),
    (".tenue", "color", "onSurfaceVariant"), (".supporting", "color", "onSurfaceVariant"),
    (".marca-txt", "color", "primary"),
    (".btn-filled", "background-color", "primary"), (".btn-filled", "color", "onPrimary"),
    (".btn-tonal", "background-color", "secondaryContainer"), (".btn-tonal", "color", "onSecondaryContainer"),
    (".btn-outlined", "border-color", "outline"), (".btn-outlined", "color", "primary"),
    (".btn-text", "color", "primary"),
    (".seg", "border-color", "outline"), (".seg", "color", "onSurface"),
    (".seg.on", "background-color", "secondaryContainer"), (".seg.on", "color", "onSecondaryContainer"),
    (".campo input", "border-color", "outline"), (".campo select", "border-color", "outline"),
    (".campo input", "color", "onSurface"), (".campo select", "color", "onSurface"),
    (".campo input", "background-color", "surfaceContainerHigh"), (".campo select", "background-color", "surfaceContainerHigh"),
    (".campo input:focus", "border-color", "primary"), (".campo select:focus", "border-color", "primary"),
    (".campo-et", "color", "onSurfaceVariant"), (".campo-et", "background-color", "surfaceContainerHigh"),
    (".sw-pista", "background-color", "surfaceContainerHighest"), (".sw-pista", "border-color", "outline"),
    (".sw-bola", "background-color", "outline"),
    (".sw.on .sw-pista", "background-color", "primary"), (".sw.on .sw-pista", "border-color", "primary"),
    (".sw.on .sw-bola", "background-color", "onPrimary"),
    (".deslizador", "background-color", "secondaryContainer"),
    (".deslizador::-webkit-slider-thumb", "background-color", "primary"),
    (".desl-valor", "color", "primary"),
    (".item", "color", "onSurface"), (".item-ico", "color", "onSurfaceVariant"),
    (".seccion", "background-color", "surfaceContainer"),
    (".seccion-tit", "color", "primary"),
    (".divisor", "background-color", "outlineVariant"),
    (".toast", "background-color", "inverseSurface"), (".toast", "color", "inverseOnSurface"),
    (".stat", "background-color", "surfaceContainerHighest"),
    (".paso", "background-color", "surfaceContainerHighest"), (".paso.on", "background-color", "primary"),
    (".tarjeta", "border-color", "outlineVariant"), (".tarjeta", "background-color", "surfaceContainerLow"),
    (".tarjeta-ico", "color", "primary"),
    (".graf-linea", "stroke", "onSurfaceVariant"), (".graf-rejilla", "stroke", "outlineVariant"),
    (".graf-eje", "fill", "onSurfaceVariant"),
    (".cmd", "background-color", "surfaceContainerLowest_fijo"),
]


def main():
    lineas = ["/* GENERADO por web/tools/generar_temas.py — no editar a mano.",
              "   Esquemas Material You (tema oscuro) derivados del color de cada rango. */", ""]
    control = []
    problemas = []
    for clave in SEMILLAS:
        e = esquema(clave)
        for a, b, minimo in CONTRASTES:
            c = contraste(e[a], e[b])
            if c < minimo:
                problemas.append(f"{clave}: {a} sobre {b} = {c:.2f} (< {minimo})")
        pref = "body.t-" + clave
        lineas.append(f"/* {clave}: semilla {hx(SEMILLAS[clave])} */")
        for sel, prop, rol in REGLAS:
            if rol is None or rol not in e:
                continue
            selector = pref if sel == "body" else f"{pref} {sel}"
            lineas.append(f"{selector} {{ {prop}: {hx(e[rol])}; }}")
        # El deslizador pinta su tramo activo con una imagen (el tamaño lo pone app.js).
        lineas.append(f"{pref} .deslizador {{ background-image: linear-gradient({hx(e['primary'])}, {hx(e['primary'])}); }}")
        # Capa de foco del control remoto con el color primario del tema
        foco = ", ".join(f"{pref}:not(.puntero) {x}:focus" for x in ("button", "input", "select", ".enfocable"))
        lineas.append(f"{foco} {{ outline: 3px solid #FFFFFF; outline-offset: 3px; box-shadow: 0 0 0 9px {hx(e['primary'])}; }}")
        lineas.append("")
        for t in (30, 80, 92):
            control.append({"semilla": hx(SEMILLAS[clave]), "tono": t, "croma": 70, "esperado": hx(tono(SEMILLAS[clave], t, 70))})

    # Colores fijos por rango (segmentos del indicador y puntos del gráfico): tono 70.
    lineas.append("/* Colores fijos de cada rango (indicador y gráfico) */")
    for clave in ("ub", "b", "ok", "a", "ua"):
        c = hx(tono(SEMILLAS[clave], 72, 70))
        lineas.append(f".r-{clave} {{ fill: {c}; stroke: {c}; }}")
        lineas.append(f".fondo-{clave} {{ background-color: {c}; }}")
    gris = hx(tono(SEMILLAS["viejo"], 40, 4))
    lineas.append(f"body.t-viejo .gauge .r-ub, body.t-viejo .gauge .r-b, body.t-viejo .gauge .r-ok, body.t-viejo .gauge .r-a, body.t-viejo .gauge .r-ua {{ fill: {gris}; stroke: {gris}; }}")
    lineas.append("")

    SALIDA.write_text("\n".join(lineas), encoding="utf-8")
    CONTROL.write_text(json.dumps(control, indent=1), encoding="utf-8")
    print(f"escrito {SALIDA.relative_to(RAIZ)} ({len(lineas)} líneas) y {CONTROL.relative_to(RAIZ)}")
    for clave in SEMILLAS:
        e = esquema(clave)
        print(f"  {clave:5s} primary {hx(e['primary'])} container {hx(e['primaryContainer'])} "
              f"valor {hx(e['onPrimaryContainer'])} contraste {contraste(e['onPrimaryContainer'], e['primaryContainer']):.1f}")
    if problemas:
        print("CONTRASTE INSUFICIENTE:\n  " + "\n  ".join(problemas))
        sys.exit(1)
    print("contrastes AA: ok")


if __name__ == "__main__":
    main()
