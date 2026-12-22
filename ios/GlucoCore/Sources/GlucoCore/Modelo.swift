import Foundation

/// Error con mensaje en español listo para mostrar.
public struct GlucoError: Error, Equatable {
    public let mensaje: String
    public init(_ mensaje: String) { self.mensaje = mensaje }
}

/// Almacén clave/valor (Llavero o UserDefaults en el iPhone, memoria en las pruebas).
public protocol KeyValue: AnyObject {
    func get(_ clave: String) -> String?
    func put(_ clave: String, _ valor: String?)
    func remove(_ clave: String)
}

public extension KeyValue {
    func get(_ clave: String, _ def: String) -> String { get(clave) ?? def }
}

public final class MemoriaKV: KeyValue {
    private var m: [String: String] = [:]
    private let lock = NSLock()
    public init() {}
    public func get(_ clave: String) -> String? { lock.lock(); defer { lock.unlock() }; return m[clave] }
    public func put(_ clave: String, _ valor: String?) { lock.lock(); defer { lock.unlock() }; m[clave] = valor }
    public func remove(_ clave: String) { lock.lock(); defer { lock.unlock() }; m[clave] = nil }
    public var claves: [String] { lock.lock(); defer { lock.unlock() }; return Array(m.keys) }
}

/// Tendencias normalizadas: -3 baja muy rápido … 0 estable … 3 sube muy rápido. nil = desconocida.
public enum Trend {
    public static func fromLibre(_ arrow: Double?) -> Int? {
        guard let a = arrow, a == a.rounded(), let n = Json.entero(a) else { return nil }
        switch n {
        case 1: return -2
        case 2: return -1
        case 3: return 0
        case 4: return 1
        case 5: return 2
        default: return nil
        }
    }

    public static func fromNightscout(_ dir: String?) -> Int? {
        switch dir?.trimmingCharacters(in: .whitespaces) {
        case "DoubleUp": return 3
        case "SingleUp": return 2
        case "FortyFiveUp": return 1
        case "Flat": return 0
        case "FortyFiveDown": return -1
        case "SingleDown": return -2
        case "DoubleDown": return -3
        default: return nil
        }
    }

    public static func arrow(_ t: Int?) -> String {
        switch t {
        case -3: return "⇊"
        case -2: return "↓"
        case -1: return "↘"
        case 0: return "→"
        case 1: return "↗"
        case 2: return "↑"
        case 3: return "⇈"
        default: return ""
        }
    }

    public static func label(_ t: Int?) -> String {
        switch t {
        case -3: return "bajando muy rápido"
        case -2: return "bajando"
        case -1: return "bajando lento"
        case 0: return "estable"
        case 1: return "subiendo lento"
        case 2: return "subiendo"
        case 3: return "subiendo muy rápido"
        default: return "tendencia desconocida"
        }
    }
}

/// Un punto del historial: hora (epoch s) y valor.
public struct Punto: Equatable, Codable {
    public var t: Int64
    public var v: Int64
    public init(_ t: Int64, _ v: Int64) { self.t = t; self.v = v }
}

/// Lectura normalizada: mismo contrato JSON que Reading.java (ver web/datos.js).
public struct Reading: Codable {
    public var ok = false
    public var mgdl: Int?
    public var trend: Int?
    public var time: Int64?
    public var patient = ""
    public var source = ""
    public var error: String?
    public var fetchedAt: Int64 = 0
    public var cached = false
    public var history: [Punto] = []
    public var sensorStart: Int64?
    public var iob: Double?, cob: Double?, reservoir: Double?
    public var pumpBattery: Int?
    public var pumpAt: Int64?

    public static let MIN_MGDL = 10, MAX_MGDL = 700
    public static let FUTURO_MAX_S: Int64 = 600
    public static let SENSOR_MAX_S: Int64 = 30 * 86400

    public init() {}

    public static func mgdlValido(_ v: Double?) -> Bool { guard let v = v else { return false }; return v >= Double(MIN_MGDL) && v <= Double(MAX_MGDL) }
    public static func mgdlValido(_ v: Int?) -> Bool { guard let v = v else { return false }; return v >= MIN_MGDL && v <= MAX_MGDL }

    public static func failure(_ source: String, _ msg: String, _ now: Int64) -> Reading {
        var r = Reading()
        r.ok = false; r.source = source; r.error = msg; r.fetchedAt = now
        return r
    }

    public func ageMinutes(_ now: Int64) -> Int? {
        guard let t = time else { return nil }
        var d = now - t
        if d < -Reading.FUTURO_MAX_S { return nil }
        if d < 0 { d = 0 }
        return Int(d / 60)
    }

    public func isFresh(_ now: Int64, _ staleMin: Int) -> Bool {
        guard Reading.mgdlValido(mgdl), let t = time else { return false }
        let d = now - t
        if d < -Reading.FUTURO_MAX_S { return false }
        return d <= Int64(staleMin) * 60
    }

    public static func sourceName(_ src: String) -> String {
        switch src {
        case "llu": return "LibreLinkUp"
        case "ns": return "Nightscout"
        case "demo": return "DEMO"
        default: return ""
        }
    }

    public func toMap(_ now: Int64, _ staleMin: Int) -> JObj {
        let v: Int? = Reading.mgdlValido(mgdl) ? mgdl : nil
        func n(_ x: Any?) -> Any { x ?? NSNull() }
        var m = JObj()
        m["ok"] = ok && v != nil
        m["mgdl"] = n(v)
        m["trend"] = n(trend)
        m["arrow"] = Trend.arrow(trend)
        m["trendText"] = Trend.label(trend)
        m["time"] = n(time)
        m["ageMin"] = n(ageMinutes(now))
        m["stale"] = !isFresh(now, staleMin)
        m["patient"] = patient
        m["source"] = source
        m["sourceName"] = Reading.sourceName(source)
        m["demo"] = source == "demo"
        m["history"] = history.map { ["t": $0.t, "v": $0.v] as JObj }
        m["error"] = n((ok && v == nil && error == nil) ? "La lectura recibida no es válida." : error)
        m["fetchedAt"] = fetchedAt
        m["cached"] = cached
        m["sensorStart"] = n(sensorStart)
        m["iob"] = n(iob)
        m["cob"] = n(cob)
        m["reservoir"] = n(reservoir)
        m["pumpBattery"] = n(pumpBattery)
        m["pumpAt"] = n(pumpAt)
        return m
    }

    public func toJson(_ now: Int64, _ staleMin: Int) -> String { Json.write(toMap(now, staleMin)) }

    /// Ordena por hora, quita repetidos (gana el último) y valores fuera del rango físico.
    public mutating func normalizeHistory() {
        let ord = history.enumerated().sorted { $0.element.t != $1.element.t ? $0.element.t < $1.element.t : $0.offset < $1.offset }.map { $0.element }
        var out: [Punto] = []
        for p in ord {
            if !(p.v >= Int64(Reading.MIN_MGDL) && p.v <= Int64(Reading.MAX_MGDL)) { continue }
            if let u = out.last, u.t == p.t { out[out.count - 1] = p; continue }
            out.append(p)
        }
        history = out
    }

    public static func sensorStartValido(_ a: Double?, _ now: Int64) -> Int64? {
        guard var v = a, v > 0 else { return nil }
        if v > 100_000_000_000 { v /= 1000 }
        let t = Int64(v)
        if t > now + FUTURO_MAX_S || now - t > SENSOR_MAX_S { return nil }
        return t
    }

    /// mg/dL de una medición: ValueInMgPerDl preferido; Value en mmol/L si es < 35.
    public static func mgdlFrom(_ meas: JObj?) -> Int? {
        var v = Json.num(meas, "ValueInMgPerDl")
        if v == nil || !(v! > 0) {
            guard let raw = Json.num(meas, "Value"), raw > 0 else { return nil }
            v = raw < 35 ? raw * 18.0182 : raw
        }
        let r = (v!).rounded(.toNearestOrAwayFromZero)
        guard r >= Double(MIN_MGDL) && r <= Double(MAX_MGDL) else { return nil }
        return Int(r)
    }
}

/// Clasificación por rangos y textos (mismos que Ranges.java).
public enum Rangos {
    public static let URG_LOW = 0, LOW = 1, IN_RANGE = 2, HIGH = 3, URG_HIGH = 4, STALE = 5
    public static let COLORES: [UInt32] = [0xFF4D6A, 0xFF9F45, 0x3DDC97, 0xFFD84D, 0xC48BFF, 0x8C95A8]
    public static let ETIQUETAS = ["URGENTE BAJA", "BAJA", "EN RANGO", "ALTA", "URGENTE ALTA", "SIN DATOS RECIENTES"]
    public static let CORTAS = ["Urgente baja", "Baja", "En rango", "Alta", "Urgente alta", "Sin datos recientes"]

    public static func clasificar(_ mgdl: Int, _ s: Settings) -> Int {
        if mgdl <= s.urgLow { return URG_LOW }
        if mgdl < s.low { return LOW }
        if mgdl >= s.urgHigh { return URG_HIGH }
        if mgdl > s.high { return HIGH }
        return IN_RANGE
    }

    public static func estado(_ r: Reading?, _ s: Settings, _ now: Int64) -> Int {
        guard let r = r, r.isFresh(now, s.staleMin), let v = r.mgdl else { return STALE }
        return clasificar(v, s)
    }

    /// Colores del rango según la paleta elegida (estándar o personalizada; las demás usan la estándar).
    public static func colores(_ s: Settings) -> [UInt32] {
        if s.palette == "personalizada", let c = Apariencia.parseColores(s.customColors) { return c + [COLORES[5]] }
        return COLORES
    }
}

public enum Apariencia {
    /// "#RRGGBB,…" (5 colores) → RGB, o nil si no es válido.
    public static func parseColores(_ txt: String?) -> [UInt32]? {
        guard let txt = txt else { return nil }
        let p = txt.split(separator: ",", omittingEmptySubsequences: false)
        guard p.count == 5 else { return nil }
        var out: [UInt32] = []
        for x in p {
            let h = x.trimmingCharacters(in: .whitespaces)
            guard h.count == 7, h.hasPrefix("#"), let v = UInt32(h.dropFirst(), radix: 16),
                  h.dropFirst().allSatisfy({ $0.isHexDigit }) else { return nil }
            out.append(v)
        }
        return out
    }

    public static func normalizarColores(_ txt: String?) -> String? {
        guard let c = parseColores(txt) else { return nil }
        return c.map { String(format: "#%06X", $0) }.joined(separator: ",")
    }
}
