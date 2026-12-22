import Foundation

public typealias JObj = [String: Any]

/// Lectura tolerante de JSON con las mismas reglas que Json.java de Android:
/// un número NaN/Infinity o un texto que no es decimal simple no cuentan como número.
public enum Json {
    public static func parse(_ texto: String?) -> Any? {
        guard let texto = texto, let d = texto.data(using: .utf8), !d.isEmpty else { return nil }
        return try? JSONSerialization.jsonObject(with: d, options: [.fragmentsAllowed])
    }

    public static func obj(_ v: Any?) -> JObj? { v as? JObj }
    public static func obj(_ m: JObj?, _ k: String) -> JObj? { m?[k] as? JObj }
    public static func arr(_ v: Any?) -> [Any]? { v as? [Any] }
    public static func arr(_ m: JObj?, _ k: String) -> [Any]? { m?[k] as? [Any] }

    /// ¿Es un booleano de JSON? (en Apple llegan como NSNumber: hay que distinguirlos de 0 y 1)
    static func esBool(_ v: Any) -> Bool {
        #if canImport(Darwin)
        if let n = v as? NSNumber { return CFGetTypeID(n) == CFBooleanGetTypeID() }
        return v is Bool
        #else
        return type(of: v) == Bool.self
        #endif
    }

    private static let numTxt = try! NSRegularExpression(pattern: "^-?\\d{1,15}(\\.\\d{1,15})?([eE][+-]?\\d{1,3})?$")

    static func coincide(_ re: NSRegularExpression, _ s: String) -> Bool {
        re.firstMatch(in: s, range: NSRange(s.startIndex..., in: s)) != nil
    }

    public static func num(_ m: JObj?, _ k: String) -> Double? { numero(m?[k]) }

    public static func numero(_ v: Any?) -> Double? {
        guard let v = v, !(v is NSNull), !esBool(v) else { return nil }
        var d: Double
        if let s = v as? String {
            let t = s.trimmingCharacters(in: .whitespaces)
            guard coincide(numTxt, t), let x = Double(t) else { return nil }
            d = x
        } else if let n = v as? NSNumber {
            d = n.doubleValue
        } else if let x = v as? Double {
            d = x
        } else if let x = v as? Int {
            d = Double(x)
        } else {
            return nil
        }
        return d.isFinite ? d : nil
    }

    /// Parte entera de un número (como intValue() de Java) sin caerse con valores enormes.
    public static func entero(_ d: Double?) -> Int? {
        guard let d = d, d.isFinite, abs(d) < 1e15 else { return nil }
        return Int(d.rounded(.towardZero))
    }

    public static func str(_ m: JObj?, _ k: String) -> String? {
        guard let v = m?[k], !(v is NSNull) else { return nil }
        if let s = v as? String { return s }
        if esBool(v) { return (v as? Bool) == true ? "true" : "false" }
        if let d = numero(v) {
            if d == d.rounded() && abs(d) < 1e15 { return String(Int64(d)) }
            return String(d)
        }
        return "\(v)"
    }

    public static func bool(_ m: JObj?, _ k: String) -> Bool {
        guard let v = m?[k], !(v is NSNull) else { return false }
        if esBool(v) { return (v as? Bool) ?? false }
        if let s = v as? String { return s.lowercased() == "true" || s == "1" }
        if let d = numero(v) { return d.rounded(.towardZero) != 0 }
        return false
    }

    /// Valor de Swift a texto JSON. nil → null; Double no finito → null.
    public static func write(_ v: Any?) -> String {
        let limpio = limpiar(v)
        guard JSONSerialization.isValidJSONObject(limpio) || !(limpio is JObj || limpio is [Any]) else { return "null" }
        if let d = try? JSONSerialization.data(withJSONObject: limpio, options: [.fragmentsAllowed, .sortedKeys]),
           let s = String(data: d, encoding: .utf8) {
            return s
        }
        return "null"
    }

    private static func limpiar(_ v: Any?) -> Any {
        guard let v0 = v else { return NSNull() }
        let mirror = Mirror(reflecting: v0)
        var v: Any = v0
        if mirror.displayStyle == .optional {              // un Int? guardado como Any
            guard let dentro = mirror.children.first?.value else { return NSNull() }
            v = dentro
        }
        if let m = v as? JObj {
            var out = JObj()
            for (k, x) in m { out[k] = limpiar(x) }
            return out
        }
        if let a = v as? [Any] { return a.map { limpiar($0) } }
        if let d = v as? Double { return d.isFinite ? d : NSNull() }
        return v
    }
}
