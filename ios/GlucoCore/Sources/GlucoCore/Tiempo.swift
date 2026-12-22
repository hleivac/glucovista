import Foundation

/// Fechas de LibreLinkUp ("M/d/yyyy h:mm:ss AM/PM") y de Nightscout (ISO 8601). Como LluTime.java.
public enum LluTime {
    private static let patron = try! NSRegularExpression(
        pattern: "^\\s*(\\d{1,2})/(\\d{1,2})/(\\d{4})\\s+(\\d{1,2}):(\\d{2})(?::(\\d{2}))?\\s*(?:([AaPp])\\.?\\s*[Mm]\\.?)?\\s*$")

    static func grupos(_ re: NSRegularExpression, _ s: String) -> [String?]? {
        let ns = s as NSString
        guard let m = re.firstMatch(in: s, range: NSRange(location: 0, length: ns.length)) else { return nil }
        return (0..<m.numberOfRanges).map { i in
            let r = m.range(at: i)
            return r.location == NSNotFound ? nil : ns.substring(with: r)
        }
    }

    public static func parseUtc(_ texto: String?) -> Int64? { parse(texto, TimeZone(identifier: "UTC")!) }

    /// Epoch en segundos o nil si el texto no es una fecha válida.
    public static func parse(_ texto: String?, _ tz: TimeZone) -> Int64? {
        guard let texto = texto, let g = grupos(patron, texto) else { return nil }
        guard let month = Int(g[1]!), let day = Int(g[2]!), let year = Int(g[3]!), var hour = Int(g[4]!), let min = Int(g[5]!) else { return nil }
        let sec = g[6].flatMap { Int($0) } ?? 0
        if month < 1 || month > 12 || day < 1 || day > 31 || min > 59 || sec > 59 || year < 2000 || year > 2100 { return nil }
        if let ap = g[7] {
            if hour < 1 || hour > 12 { return nil }
            let pm = ap.lowercased() == "p"
            if hour == 12 { hour = pm ? 12 : 0 } else if pm { hour += 12 }
        } else if hour > 23 {
            return nil
        }
        return epoch(year, month, day, hour, min, sec, tz)
    }

    /// Fecha estricta (31 de febrero → nil). En horas que no existen por cambio de horario, nil.
    static func epoch(_ y: Int, _ mo: Int, _ d: Int, _ h: Int, _ mi: Int, _ s: Int, _ tz: TimeZone) -> Int64? {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = tz
        let c = DateComponents(year: y, month: mo, day: d, hour: h, minute: mi, second: s)
        guard c.isValidDate(in: cal), let f = cal.date(from: c) else { return nil }
        let v = cal.dateComponents([.year, .month, .day, .hour, .minute, .second], from: f)
        guard v.year == y, v.month == mo, v.day == d, v.hour == h, v.minute == mi, v.second == s else { return nil }
        return Int64(f.timeIntervalSince1970.rounded(.down))
    }

    public static func formatUtc(_ t: Int64) -> String {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = TimeZone(identifier: "UTC")!
        let c = cal.dateComponents([.year, .month, .day, .hour, .minute, .second], from: Date(timeIntervalSince1970: TimeInterval(t)))
        let h = c.hour!, h12 = h % 12 == 0 ? 12 : h % 12
        return "\(c.month!)/\(c.day!)/\(c.year!) \(h12):\(String(format: "%02d", c.minute!)):\(String(format: "%02d", c.second!)) \(h < 12 ? "AM" : "PM")"
    }

    private static let iso = try! NSRegularExpression(
        pattern: "^(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})(?:\\.\\d+)?(Z|[+-]\\d{2}:?\\d{2})?$")

    /// ISO 8601 a epoch s; sin zona se toma como UTC. nil si no se puede leer.
    public static func isoUtc(_ s: String?) -> Int64? {
        guard let s = s, let g = grupos(iso, s.trimmingCharacters(in: .whitespaces)) else { return nil }
        guard let y = Int(g[1]!), let mo = Int(g[2]!), let d = Int(g[3]!), let h = Int(g[4]!), let mi = Int(g[5]!), let se = Int(g[6]!) else { return nil }
        guard h <= 23, mi <= 59, se <= 59, var t = epoch(y, mo, d, h, mi, se, TimeZone(identifier: "UTC")!) else { return nil }
        if let z = g[7], z != "Z" {
            let dz = z.replacingOccurrences(of: ":", with: "")
            let chars = Array(dz)
            guard chars.count == 5, let hh = Int(String(chars[1...2])), let mm = Int(String(chars[3...4])) else { return nil }
            let off = Int64(hh * 3600 + mm * 60)
            t -= chars[0] == "+" ? off : -off
        }
        return t
    }
}

/// Reglas de red (como RedSegura.java): qué es la red local y cuándo una URL http:// sale a internet.
public enum RedSegura {
    public static func host(_ normalizada: String) -> String {
        guard let r = normalizada.range(of: "://") else { return "" }
        let resto = normalizada[r.upperBound...]
        let fin = resto.firstIndex(of: "/") ?? resto.endIndex
        let h = resto[..<fin].lowercased()
        if h.hasPrefix("[") {
            if let k = h.firstIndex(of: "]") { return String(h[h.index(after: h.startIndex)..<k]) }
            return h
        }
        if let k = h.lastIndex(of: ":") { return String(h[..<k]) }
        return h
    }

    private static let ipv4 = try! NSRegularExpression(pattern: "^\\d{1,3}(\\.\\d{1,3}){3}$")

    public static func esLocal(_ host: String?) -> Bool {
        guard let host = host, !host.isEmpty else { return false }
        let h = host.lowercased()
        if h == "localhost" || h.hasSuffix(".local") { return true }
        if h.contains(":") {
            return h == "::1" || h.hasPrefix("fc") || h.hasPrefix("fd") || h.hasPrefix("fe8")
                || h.hasPrefix("fe9") || h.hasPrefix("fea") || h.hasPrefix("feb")
        }
        if Json.coincide(ipv4, h) {
            let p = h.split(separator: ".").compactMap { Int($0) }
            guard p.count == 4, p.allSatisfy({ $0 <= 255 }) else { return false }
            let a = p[0], b = p[1]
            return a == 10 || a == 127 || (a == 192 && b == 168) || (a == 172 && b >= 16 && b <= 31) || (a == 169 && b == 254)
        }
        return !h.contains(".")
    }

    public static func httpPublico(_ normalizada: String?) -> Bool {
        guard let n = normalizada, n.lowercased().hasPrefix("http://") else { return false }
        return !esLocal(host(n))
    }
}
