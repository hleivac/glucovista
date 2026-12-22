import Foundation

/// Textos de los widgets (como WidgetTexto.java): delta de 5 min, cabecera y pie como el diseño.
public enum WidgetTexto {
    public static let MGDL_POR_MMOL = 18.0182

    /// "hace 3 min", "hace 2 h 5 min"… (como Ranges.ageText)
    public static func textoEdad(_ min: Int?) -> String {
        guard let m = min else { return "hora desconocida" }
        if m <= 0 { return "ahora" }
        if m < 60 { return "hace \(m) min" }
        let h = m / 60, r = m % 60
        if h >= 48 { return "hace \(h / 24) días" }
        return "hace \(h) h" + (r > 0 ? " \(r) min" : "")
    }

    /// "112" o "6,2" (coma decimal).
    public static func textoValor(_ mg: Int?, _ unidad: String) -> String {
        let mmol = unidad == "mmol"
        guard let mg = mg else { return mmol ? "-,-" : "---" }
        if !mmol { return String(mg) }
        let d = Int64((Double(mg) / MGDL_POR_MMOL * 10).rounded(.toNearestOrAwayFromZero))
        return "\(d / 10),\(d % 10)"
    }

    public static func nombreUnidad(_ u: String) -> String { u == "mmol" ? "mmol/L" : "mg/dL" }

    /// Cambio en 5 min (mg/dL) con la lectura más cercana a 5 min antes (entre 2,5 y 10 min).
    public static func delta5(_ r: Reading?) -> Double? {
        guard let r = r, let v = r.mgdl, let t = r.time else { return nil }
        let objetivo = t - 300
        var mejor: Punto?
        for p in r.history {
            let dt = t - p.t
            if dt < 150 || dt > 600 { continue }
            if mejor == nil || abs(p.t - objetivo) < abs(mejor!.t - objetivo) { mejor = p }
        }
        guard let m = mejor else { return nil }
        let d = Double(Int64(v) - m.v) * 300 / Double(t - m.t)
        return abs(d) > 100 ? nil : d
    }

    public static func textoDelta(_ d: Double?, _ unidad: String) -> String {
        guard let d = d, !d.isNaN else { return "" }
        let s: String, v: Double
        if unidad == "mmol" {
            v = d / MGDL_POR_MMOL
            let x = Int64((abs(v) * 10).rounded(.toNearestOrAwayFromZero))
            s = "\(x / 10),\(x % 10)"
        } else {
            v = (d + 0.5).rounded(.down)     // Math.round de Java
            s = String(Int64(abs(v)))
        }
        if s == "0" || s == "0,0" { return "±0" }
        return (v > 0 ? "+" : "−") + s
    }

    public static func primerNombre(_ n: String?) -> String {
        let t = (n ?? "").trimmingCharacters(in: .whitespaces)
        guard let i = t.firstIndex(of: " ") else { return t }
        return String(t[..<i])
    }

    public static func edadCorta(_ r: Reading?, _ now: Int64) -> String {
        guard let m = r?.ageMinutes(now) else { return "" }
        if m <= 0 { return "ahora" }
        return m < 60 ? "\(m) min" : "\(m / 60) h"
    }

    static func urgente(_ e: Int) -> Bool { e == Rangos.URG_LOW || e == Rangos.URG_HIGH }

    static func lineas(_ r: Reading?, _ estado: Int, _ now: Int64) -> (String, String) {
        guard let r = r, Reading.mgdlValido(r.mgdl) else { return ("Sin datos", r?.error != nil ? "sin conexión" : "leyendo…") }
        let edad = r.ageMinutes(now)
        if estado == Rangos.STALE { return ("Sin datos", edad == nil ? "hora desconocida" : textoEdad(edad)) }
        return (Rangos.CORTAS[estado], textoEdad(edad))
    }

    public static func cabecera(_ r: Reading?, _ estado: Int, _ now: Int64, _ nombre: String, _ hora: String, _ grafico: Bool) -> (String, String) {
        guard let r = r, Reading.mgdlValido(r.mgdl), estado != Rangos.STALE else { return ("Sin datos", "") }
        if urgente(estado) { return (Rangos.ETIQUETAS[estado], "") }
        if grafico { return (hora.isEmpty ? nombre : nombre + " · " + hora, "") }
        return (nombre, edadCorta(r, now))
    }

    public static func pie(_ r: Reading?, _ estado: Int, _ now: Int64, _ unidad: String, _ grafico: Bool) -> String {
        let ln = lineas(r, estado, now)
        guard let r = r, Reading.mgdlValido(r.mgdl), estado != Rangos.STALE else { return ln.1 }
        let d = textoDelta(delta5(r), unidad)
        let base = urgente(estado) ? ln.1 : (grafico ? nombreUnidad(unidad) : ln.0.lowercased())
        if d.isEmpty { return base }
        return grafico && !urgente(estado) ? base + " · " + d : d + " · " + base
    }
}
