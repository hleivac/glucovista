import Foundation

/// Datos simulados (sin cuenta) para probar la interfaz. Determinista según la hora (como Demo.java).
public enum Demo {
    static let CICLO = ["rango", "alta", "urgalta", "rango", "baja", "urgbaja", "sindatos"]

    public static func escenarioEfectivo(_ sc: String, _ now: Int64) -> String {
        if sc == "ciclo" { return CICLO[Int((now / 60) % Int64(CICLO.count))] }
        return Settings.SCENARIOS.contains(sc) ? sc : "rango"
    }

    public static func generate(_ escenario: String, _ now: Int64) -> Reading {
        let sc = escenarioEfectivo(escenario, now)
        var target = 112, trend = 0
        var last = now - (now % 60)
        switch sc {
        case "baja": target = 63; trend = -1
        case "urgbaja": target = 49; trend = -2
        case "alta": target = 214; trend = 1
        case "urgalta": target = 292; trend = 2
        case "sindatos": target = 131; trend = 0; last = now - 38 * 60
        default: break
        }
        let minuto = Double((now / 60) % 1000)
        let actual = target + Int((2.5 * sin(minuto * 0.9)).rounded(.toNearestOrAwayFromZero))
        var r = Reading()
        r.ok = true
        r.source = "demo"
        r.patient = "Paciente de prueba"
        r.fetchedAt = now
        r.mgdl = actual
        r.trend = trend
        r.time = last
        let paso: Int64 = 300
        var inicio = last - 12 * 3600
        inicio -= inicio % paso
        var t = inicio
        while t < last {
            let h = Double(t) / 3600
            let base = 132 + 48 * sin(h / 24 * 2 * Double.pi * 2.3) + 18 * sin(h * 1.7) + 6 * sin(h * 7.1)
            let k = Double(last - t) / 5400
            let cerca = Double(actual) - Double(trend) * 7 * (Double(last - t) / 900)
            let v = k >= 1 ? base : base * k + cerca * (1 - k)
            r.history.append(Punto(t, Int64(max(40, min(400, v.rounded(.toNearestOrAwayFromZero))))))
            t += paso
        }
        r.history.append(Punto(last, Int64(actual)))
        r.normalizeHistory()
        return r
    }
}

/// Historial local (como Historial.java): 50 h de glucosa y 5 días de reservorio.
/// Viene APAGADO: apagado no guarda nada y borra lo que hubiera. Es de una sola persona.
public final class Historial {
    public static let GLU_S: Int64 = 50 * 3600, GLU_PASO_S: Int64 = 240
    public static let RES_S: Int64 = 5 * 86400, RES_PASO_S: Int64 = 1800
    static let K_ID = "hist.id", K_GLU = "hist.glu", K_RES = "hist.res", K_ON = "hist.on"

    let kv: KeyValue
    private let lock = NSRecursiveLock()

    public init(_ kv: KeyValue) { self.kv = kv }

    public func agregar(_ id: String, _ r: Reading, _ now: Int64) {
        lock.lock(); defer { lock.unlock() }
        guard r.ok else { return }
        if !activo() { borrarSiHay(); return }
        if id != kv.get(Historial.K_ID) {
            borrar()
            kv.put(Historial.K_ID, id)
        }
        var g = leer(Historial.K_GLU)
        for p in r.history { poner(&g, p.t, p.v, now) }
        if let t = r.time, let v = r.mgdl { poner(&g, t, Int64(v), now) }
        g = g.filter { $0.key >= now - Historial.GLU_S }
        kv.put(Historial.K_GLU, escribir(g))

        if let res = r.reservoir, let at = r.pumpAt, res >= 0, res <= 1000, at <= now + Reading.FUTURO_MAX_S {
            var m = leer(Historial.K_RES)
            let val = Int64((res * 10).rounded(.toNearestOrAwayFromZero))
            let u = m.keys.max().map { ($0, m[$0]!) }
            let nuevo = u == nil || (at > u!.0 && (at - u!.0 >= Historial.RES_PASO_S || val > u!.1))
            if nuevo { m[at] = val }
            m = m.filter { $0.key >= now - Historial.RES_S }
            kv.put(Historial.K_RES, escribir(m))
        }
    }

    /// {"glu":[[t,v]],"res":[[t,u]]} desde `desde` (glucosa) y `desdeRes` (reservorio).
    public func mapa(_ desde: Int64, _ desdeRes: Int64) -> JObj {
        lock.lock(); defer { lock.unlock() }
        if !activo() {
            borrarSiHay()
            return ["glu": [Any](), "res": [Any]()]
        }
        let g = leer(Historial.K_GLU).filter { $0.key >= desde }.sorted { $0.key < $1.key }
        let r = leer(Historial.K_RES).filter { $0.key >= desdeRes }.sorted { $0.key < $1.key }
        return ["glu": g.map { [$0.key, $0.value] as [Any] }, "res": r.map { [$0.key, Double($0.value) / 10] as [Any] }]
    }

    public func activo() -> Bool { lock.lock(); defer { lock.unlock() }; return kv.get(Historial.K_ON) == "1" }

    private func borrarSiHay() {
        if kv.get(Historial.K_GLU) != nil || kv.get(Historial.K_RES) != nil || kv.get(Historial.K_ID) != nil { borrar() }
    }

    public func activar(_ si: Bool) {
        lock.lock(); defer { lock.unlock() }
        if si { kv.put(Historial.K_ON, "1") } else { borrar(); kv.remove(Historial.K_ON) }
    }

    public func borrar() {
        lock.lock(); defer { lock.unlock() }
        kv.remove(Historial.K_ID)
        kv.remove(Historial.K_GLU)
        kv.remove(Historial.K_RES)
    }

    private func poner(_ g: inout [Int64: Int64], _ t: Int64, _ v: Int64, _ now: Int64) {
        if v < Int64(Reading.MIN_MGDL) || v > Int64(Reading.MAX_MGDL) || t <= 0 || t > now + Reading.FUTURO_MAX_S { return }
        if g.keys.contains(where: { abs($0 - t) < Historial.GLU_PASO_S }) { return }
        g[t] = v
    }

    private func leer(_ k: String) -> [Int64: Int64] {
        var g: [Int64: Int64] = [:]
        guard let s = kv.get(k), !s.isEmpty else { return g }
        for par in s.split(separator: ";") {
            let p = par.split(separator: ",", omittingEmptySubsequences: false)
            if p.count == 2, let t = Int64(p[0]), let v = Int64(p[1]) { g[t] = v }
        }
        return g
    }

    private func escribir(_ g: [Int64: Int64]) -> String {
        g.keys.sorted().map { "\($0),\(g[$0]!)" }.joined(separator: ";")
    }
}

/// Personas extra de la vista Familia: hasta 4 sitios de Nightscout (como Familia.java).
/// Todo va al Llavero: nombre, dirección y token son datos de salud de otras personas.
public final class Familia {
    public static let MAX = 4

    public struct Persona { public var nombre = "", url = "", token = "" }

    let kv: KeyValue
    private let lock = NSRecursiveLock()
    public init(_ kv: KeyValue) { self.kv = kv }

    public func lista() -> [Persona] {
        lock.lock(); defer { lock.unlock() }
        var out: [Persona] = []
        for i in 0..<Familia.MAX {
            let u = kv.get("f\(i).url", "")
            if u.isEmpty { continue }
            out.append(Persona(nombre: kv.get("f\(i).nombre", ""), url: u, token: kv.get("f\(i).token", "")))
        }
        return out
    }

    public func agregar(_ nombre: String?, _ url: String?, _ token: String?) throws {
        lock.lock(); defer { lock.unlock() }
        var l = lista()
        if l.count >= Familia.MAX { throw GlucoError("Se pueden agregar hasta \(Familia.MAX) personas.") }
        var n = (nombre ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        if n.isEmpty { throw GlucoError("Escribe el nombre de la persona.") }
        if n.count > 30 { n = String(n.prefix(30)) }
        guard let u = Nightscout.normalizeUrl(url) else { throw GlucoError("La dirección de Nightscout no es válida.") }
        let tk = (token ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        if tk.count > 200 { throw GlucoError("El token es demasiado largo.") }
        if !tk.isEmpty && RedSegura.httpPublico(u) { throw GlucoError(Nightscout.MSG_HTTP_TOKEN) }
        if l.contains(where: { Nightscout.destino($0.url) == Nightscout.destino(u) }) { throw GlucoError("Ese Nightscout ya está en la lista.") }
        l.append(Persona(nombre: n, url: u, token: tk))
        escribir(l)
    }

    public func quitar(_ i: Int) {
        lock.lock(); defer { lock.unlock() }
        var l = lista()
        guard i >= 0 && i < l.count else { return }
        l.remove(at: i)
        escribir(l)
    }

    public func borrarTodo() { lock.lock(); defer { lock.unlock() }; escribir([]) }

    private func escribir(_ l: [Persona]) {
        for i in 0..<Familia.MAX {
            if i < l.count {
                kv.put("f\(i).nombre", l[i].nombre)
                kv.put("f\(i).url", l[i].url)
                if l[i].token.isEmpty { kv.remove("f\(i).token") } else { kv.put("f\(i).token", l[i].token) }
            } else {
                kv.remove("f\(i).nombre"); kv.remove("f\(i).url"); kv.remove("f\(i).token")
            }
        }
    }
}
