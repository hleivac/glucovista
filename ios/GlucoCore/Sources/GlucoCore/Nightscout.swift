import Foundation

/// Cliente de Nightscout (como Nightscout.java): GET /api/v1/entries/sgv.json y devicestatus.
public final class Nightscout {
    public static let COUNT = 160
    public static let DS_COUNT = 6
    public static let DS_MAX_S: Int64 = 30 * 60
    public static let MSG_HTTP_TOKEN = "Por seguridad, el token solo se envía por https:// (o por http:// dentro de tu red local: 192.168.x.x, 10.x.x.x o nombres .local)."

    let http: Transporte
    public init(_ http: Transporte) { self.http = http }

    private static let reEsquema = try! NSRegularExpression(pattern: "^https?://", options: .caseInsensitive)
    private static let reUrl = try! NSRegularExpression(pattern: "^https?://[A-Za-z0-9.\\-\\[\\]:]+(/[^\\s?#]*)?$", options: .caseInsensitive)

    /// Acepta con o sin https:// y con o sin "/" final. nil si no es una URL usable.
    public static func normalizeUrl(_ raw: String?) -> String? {
        guard let raw = raw else { return nil }
        var u = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if u.isEmpty { return nil }
        if !Json.coincide(reEsquema, u) { u = "https://" + u }
        while u.hasSuffix("/") { u.removeLast() }
        return Json.coincide(reUrl, u) ? u : nil
    }

    /// Esquema y host en minúsculas, para comparar destinos.
    public static func destino(_ n: String) -> String {
        guard let r = n.range(of: "://") else { return n.lowercased() }
        let resto = n[r.upperBound...]
        let fin = resto.firstIndex(of: "/") ?? n.endIndex
        return n[..<fin].lowercased() + n[fin...]
    }

    public static func buildUrl(_ base: String, _ token: String, _ ruta: String = "/api/v1/entries/sgv.json", _ count: Int = COUNT) throws -> String {
        guard let u = normalizeUrl(base) else { throw GlucoError("La dirección de Nightscout no es válida.") }
        if !token.isEmpty && RedSegura.httpPublico(u) { throw GlucoError(MSG_HTTP_TOKEN) }
        var q = u + ruta + "?count=\(count)"
        if !token.isEmpty {
            var permitidos = CharacterSet.alphanumerics
            permitidos.insert(charactersIn: "-._*")
            guard let t = token.addingPercentEncoding(withAllowedCharacters: permitidos) else { throw GlucoError("Token inválido") }
            q += "&token=" + t
        }
        return q
    }

    static let cabeceras = ["Accept": "application/json", "Cache-Control": "no-cache"]

    public func fetch(_ cfg: Settings, _ now: Int64) async throws -> Reading {
        let r = try await http.send("GET", Nightscout.buildUrl(cfg.nsUrl, cfg.nsToken), Nightscout.cabeceras, nil)
        if r.code == 401 || r.code == 403 { throw GlucoError("Nightscout rechazó el acceso: revisa el token.") }
        if r.code == 404 { throw GlucoError("No encontré la API de Nightscout en esa dirección.") }
        if r.code >= 500 { throw GlucoError("Nightscout no responde (HTTP \(r.code)). Se reintentará.") }
        if r.code >= 400 { throw GlucoError("Nightscout respondió con error (HTTP \(r.code)).") }
        return try Nightscout.parse(r.body, now)
    }

    public static func parse(_ body: String, _ now: Int64) throws -> Reading {
        guard let list = Json.arr(Json.parse(body)) else { throw GlucoError("La dirección no parece ser un Nightscout (respuesta no válida).") }
        if list.isEmpty { throw GlucoError("Nightscout no tiene lecturas.") }
        var r = Reading()
        r.source = "ns"
        r.fetchedAt = now
        var newest: JObj?, newestT: Int64?, primera: JObj?
        let limite = now + Reading.FUTURO_MAX_S
        for o in list {
            guard let e = Json.obj(o) else { continue }
            let sgv = Json.num(e, "sgv")
            guard Reading.mgdlValido(sgv) else { continue }
            if primera == nil { primera = e }
            guard let t = timeOf(e), t <= limite else { continue }
            r.history.append(Punto(t, Int64(sgv!.rounded(.toNearestOrAwayFromZero))))
            if newestT == nil || t > newestT! { newest = e; newestT = t }
        }
        guard let p = primera else { throw GlucoError("Nightscout no tiene lecturas de glucosa válidas.") }
        if newest == nil { newest = p; newestT = nil }
        r.mgdl = Int(Json.num(newest, "sgv")!.rounded(.toNearestOrAwayFromZero))
        r.trend = Trend.fromNightscout(Json.str(newest, "direction"))
        r.time = newestT
        r.normalizeHistory()
        r.ok = true
        return r
    }

    /// Completa iob, cob, reservorio y batería con lo más reciente de devicestatus. Opcional.
    public func fetchDeviceStatus(_ cfg: Settings, _ r: inout Reading, _ now: Int64) async throws {
        let resp = try await http.send("GET", Nightscout.buildUrl(cfg.nsUrl, cfg.nsToken, "/api/v1/devicestatus.json", Nightscout.DS_COUNT), Nightscout.cabeceras, nil)
        if resp.code != 200 { return }
        Nightscout.parseDeviceStatus(resp.body, &r, now)
    }

    public static func parseDeviceStatus(_ body: String, _ r: inout Reading, _ now: Int64) {
        guard let list = Json.arr(Json.parse(body)) else { return }
        for o in list {
            guard let e = Json.obj(o) else { continue }
            guard let t = LluTime.isoUtc(Json.str(e, "created_at")) ?? timeOf(e),
                  t <= now + Reading.FUTURO_MAX_S, now - t <= DS_MAX_S else { continue }
            let loop = Json.obj(e, "loop"), aps = Json.obj(e, "openaps"), pump = Json.obj(e, "pump")
            var algo = false
            if r.iob == nil {
                var v = Json.num(Json.obj(loop, "iob"), "iob")
                if v == nil { v = Json.num(Json.obj(aps, "iob"), "iob") }
                if v == nil, let a = Json.arr(aps, "iob"), let p = a.first { v = Json.num(Json.obj(p), "iob") }
                if v == nil { v = Json.num(Json.obj(pump, "iob"), "bolusiob") }
                if v == nil { v = Json.num(Json.obj(pump, "iob"), "iob") }
                r.iob = enRango(v, -10, 60); algo = algo || r.iob != nil
            }
            if r.cob == nil {
                var v = Json.num(Json.obj(loop, "cob"), "cob")
                if v == nil { v = Json.num(Json.obj(aps, "suggested"), "COB") }
                if v == nil { v = Json.num(Json.obj(aps, "enacted"), "COB") }
                r.cob = enRango(v, 0, 600); algo = algo || r.cob != nil
            }
            if r.reservoir == nil { r.reservoir = enRango(Json.num(pump, "reservoir"), 0, 1000); algo = algo || r.reservoir != nil }
            if r.pumpBattery == nil, let b = enRango(Json.num(Json.obj(pump, "battery"), "percent"), 0, 100) {
                r.pumpBattery = Int(b.rounded(.toNearestOrAwayFromZero)); algo = true
            }
            if algo && (r.pumpAt == nil || t > r.pumpAt!) { r.pumpAt = t }
        }
    }

    static func enRango(_ v: Double?, _ lo: Double, _ hi: Double) -> Double? {
        guard let v = v, v >= lo, v <= hi else { return nil }
        return v
    }

    /// "date" en milisegundos (o "mills"). nil si no se puede leer.
    static func timeOf(_ e: JObj?) -> Int64? {
        guard let d = Json.num(e, "date") ?? Json.num(e, "mills"), d > 0, d >= 100_000_000_000, d < 1e15 else { return nil }
        return Int64(d / 1000)
    }
}
