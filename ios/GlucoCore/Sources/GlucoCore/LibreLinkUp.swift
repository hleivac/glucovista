import Foundation

/// Cliente de LibreLinkUp (API de la app de seguidores), como LibreLinkUp.java.
/// Guarda la sesión (token, vencimiento, Account-Id, servidor, versión) y la reutiliza.
public final class LibreLinkUp {
    public static let DEFAULT_VERSION = "4.16.0"
    public static let GLOBAL = "https://api.libreview.io"
    static let UA = "Mozilla/5.0 (Linux; Android 13; Pixel 6) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
    static let MAX_LOGIN_STEPS = 4
    static let TOKEN_MARGIN_S: Int64 = 300
    static let PATIENT_REFRESH_S: Int64 = 3600
    /// Claves de la sesión que van al Llavero.
    public static let SECRETOS = ["llu.token", "llu.account", "llu.sal", "llu.owner"]

    public static let MSG_TERMS = "LibreLinkUp pide aceptar términos nuevos: abre la app oficial LibreLinkUp con la cuenta seguidora, acéptalos y vuelve a intentar."
    public static let MSG_LOGIN = "LibreLinkUp no aceptó el ingreso: revisa el correo y la contraseña de la cuenta seguidora."
    public static let MSG_NO_PATIENT = "Esta cuenta no sigue a ningún paciente."
    public static let MSG_LOOP = "LibreLinkUp redirigió demasiadas veces; intenta elegir la región manualmente."
    public static let MSG_RATE = "LibreLinkUp está limitando las consultas; espera unos minutos."

    let http: Transporte
    let store: KeyValue

    struct AuthExpired: Error {}

    public init(_ http: Transporte, _ store: KeyValue) { self.http = http; self.store = store }

    public static func serverFor(_ region: String?) -> String {
        guard let r = region, !r.isEmpty, r != "auto", r != "global" else { return GLOBAL }
        return "https://api-\(r).libreview.io"
    }

    private static let rePid = try! NSRegularExpression(pattern: "^[A-Za-z0-9-]{1,80}$")
    private static let reVersion = try! NSRegularExpression(pattern: "^[0-9][0-9.]{0,15}$")
    private static let reRegion = try! NSRegularExpression(pattern: "^[a-z0-9]{2,5}$")
    static func pidValido(_ p: String?) -> Bool { p != nil && Json.coincide(rePid, p!) }

    public func fetch(_ cfg: Settings, _ now: Int64, _ tz: TimeZone) async throws -> Reading {
        try await conSesion(cfg, now) { try await self.readPatient(now, tz) }
    }

    public struct Persona { public let id: String; public var r: Reading }

    public func family(_ cfg: Settings, _ now: Int64, _ tz: TimeZone) async throws -> [Persona] {
        try await conSesion(cfg, now) { try await self.readFamily(now, tz) }
    }

    public static func elegir(_ store: KeyValue, _ pid: String?, _ now: Int64) throws {
        guard pidValido(pid) else { throw GlucoError("Identificador de paciente inválido.") }
        store.put("llu.elegido", pid)
        store.put("llu.patient", pid)
        store.put("llu.patientAt", String(now))
        store.put("llu.patientName", "")
    }

    /// Ingresa si hace falta y, si el servidor rechaza el token, vuelve a ingresar una sola vez.
    func conSesion<T>(_ cfg: Settings, _ now: Int64, _ paso: () async throws -> T) async throws -> T {
        if cfg.lluEmail.isEmpty || cfg.lluPassword.isEmpty { throw GlucoError("Falta el correo o la contraseña de LibreLinkUp") }
        let dueno = owner(cfg)
        if !sessionValid(dueno, now) { try await login(cfg, dueno, now) }
        do {
            return try await paso()
        } catch is AuthExpired {
            clearToken()
            try await login(cfg, dueno, now)
            do {
                return try await paso()
            } catch is AuthExpired {
                clearToken()
                throw GlucoError("LibreLinkUp rechazó la sesión; revisa la cuenta.")
            }
        }
    }

    func readFamily(_ now: Int64, _ tz: TimeZone) async throws -> [Persona] {
        guard let list = Json.arr(try await getJson("/llu/connections"), "data"), !list.isEmpty else { throw GlucoError(LibreLinkUp.MSG_NO_PATIENT) }
        var out: [Persona] = []
        for o in list {
            guard let c = Json.obj(o), let pid = Json.str(c, "patientId"), LibreLinkUp.pidValido(pid) else { continue }
            var r = Reading()
            r.source = "llu"
            r.patient = LibreLinkUp.fullName(c)
            r.fetchedAt = now
            let meas = Json.obj(c, "glucoseMeasurement")
            r.mgdl = Reading.mgdlFrom(meas)
            r.trend = Trend.fromLibre(Json.num(meas, "TrendArrow"))
            r.time = LibreLinkUp.timeOf(meas, tz, now)
            r.sensorStart = LibreLinkUp.sensorStartOf(nil, c, now)
            r.ok = r.mgdl != nil
            if !r.ok { r.error = "Sin lecturas todavía." }
            out.append(Persona(id: pid, r: r))
            if out.count >= 20 { break }
        }
        if out.isEmpty { throw GlucoError(LibreLinkUp.MSG_NO_PATIENT) }
        return out
    }

    // MARK: - Sesión

    /// Huella de la cuenta dueña de la sesión: HMAC-SHA256 con una sal aleatoria propia del equipo.
    public func owner(_ cfg: Settings) -> String {
        var sal = store.get("llu.sal", "")
        if sal.count < 32 {
            sal = Hash.randomHex(16)
            store.put("llu.sal", sal)
        }
        return Hash.hmacSha256Hex(sal, cfg.lluEmail.lowercased() + "\n" + cfg.lluPassword + "\n" + cfg.lluRegion)
    }

    func sessionValid(_ dueno: String, _ now: Int64) -> Bool {
        guard dueno == store.get("llu.owner", "") else { return false }
        let tok = store.get("llu.token", "")
        let exp = Int64(store.get("llu.expires", "0")) ?? 0
        return !tok.isEmpty && exp - LibreLinkUp.TOKEN_MARGIN_S > now && !store.get("llu.account", "").isEmpty
    }

    func clearToken() {
        store.remove("llu.token")
        store.remove("llu.expires")
    }

    func version() -> String { store.get("llu.version", LibreLinkUp.DEFAULT_VERSION) }

    func headers(_ auth: Bool) -> [String: String] {
        var h = ["product": "llu.android", "version": version(), "Accept": "application/json",
                 "Content-Type": "application/json", "Cache-Control": "no-cache", "User-Agent": LibreLinkUp.UA]
        if auth {
            h["Authorization"] = "Bearer " + store.get("llu.token", "")
            h["Account-Id"] = store.get("llu.account", "")
        }
        return h
    }

    func login(_ cfg: Settings, _ dueno: String, _ now: Int64) async throws {
        var server = LibreLinkUp.serverFor(cfg.lluRegion)
        let payload = Json.write(["email": cfg.lluEmail, "password": cfg.lluPassword] as JObj)
        for _ in 0...LibreLinkUp.MAX_LOGIN_STEPS {
            let r = try await http.send("POST", server + "/llu/auth/login", headers(false), payload)
            if r.code == 429 { throw GlucoError(LibreLinkUp.MSG_RATE) }
            guard let json = Json.obj(Json.parse(r.body)) else {
                if r.code >= 500 { throw GlucoError("LibreLinkUp no responde (HTTP \(r.code)). Se reintentará.") }
                throw GlucoError("Respuesta inesperada de LibreLinkUp (HTTP \(r.code)).")
            }
            let status = Json.num(json, "status")
            let data = Json.obj(json, "data")
            if let mv = Json.str(data, "minimumVersion")?.trimmingCharacters(in: .whitespaces), !mv.isEmpty, mv != version() {
                guard Json.coincide(LibreLinkUp.reVersion, mv) else { throw GlucoError("LibreLinkUp pidió una versión inválida.") }
                store.put("llu.version", mv)
                continue
            }
            if Json.bool(data, "redirect") {
                let reg = (Json.str(data, "region") ?? "").trimmingCharacters(in: .whitespaces).lowercased()
                guard Json.coincide(LibreLinkUp.reRegion, reg) else { throw GlucoError("LibreLinkUp indicó una región inválida.") }
                server = LibreLinkUp.serverFor(reg)
                continue
            }
            if Json.entero(status) == 4 { throw GlucoError(LibreLinkUp.MSG_TERMS) }
            let ticket = Json.obj(data, "authTicket")
            guard let token = Json.str(ticket, "token"), !token.isEmpty else {
                if r.code >= 500 { throw GlucoError("LibreLinkUp no responde (HTTP \(r.code)). Se reintentará.") }
                throw GlucoError(LibreLinkUp.MSG_LOGIN)
            }
            guard let userId = Json.str(Json.obj(data, "user"), "id"), !userId.isEmpty else {
                throw GlucoError("LibreLinkUp devolvió un ingreso incompleto.")
            }
            var exp: Int64 = 0
            if let e = Json.num(ticket, "expires"), e > 0, e < 1e15 { exp = Int64(e) }
            if exp > 100_000_000_000 { exp /= 1000 }
            if exp <= now { exp = now + 1800 }
            store.put("llu.token", token)
            store.put("llu.expires", String(exp))
            store.put("llu.account", Hash.sha256Hex(userId))
            store.put("llu.server", server)
            store.put("llu.owner", dueno)
            store.remove("llu.patient")
            store.remove("llu.patientAt")
            return
        }
        throw GlucoError(LibreLinkUp.MSG_LOOP)
    }

    // MARK: - Datos

    private func getJson(_ path: String) async throws -> JObj {
        let server = store.get("llu.server", LibreLinkUp.GLOBAL)
        let r = try await http.send("GET", server + path, headers(true), nil)
        if r.code == 401 || r.code == 403 { throw AuthExpired() }
        if r.code == 429 { throw GlucoError(LibreLinkUp.MSG_RATE) }
        guard let json = Json.obj(Json.parse(r.body)) else {
            if r.code >= 500 { throw GlucoError("LibreLinkUp no responde (HTTP \(r.code)). Se reintentará.") }
            throw GlucoError("Respuesta inesperada de LibreLinkUp (HTTP \(r.code)).")
        }
        if let st = Json.num(json, "status") {
            let codigo = Json.entero(st) ?? -1
            if codigo == 4 { throw GlucoError(LibreLinkUp.MSG_TERMS) }
            if codigo != 0 {
                if let m = Json.str(Json.obj(json, "error"), "message"), m.lowercased().contains("token") { throw AuthExpired() }
                throw GlucoError("LibreLinkUp devolvió un error (código \(codigo)).")
            }
        }
        return json
    }

    func readPatient(_ now: Int64, _ tz: TimeZone) async throws -> Reading {
        var pid = store.get("llu.patient", "")
        let pidAt = Int64(store.get("llu.patientAt", "0")) ?? 0
        var fallbackMeas: JObj?
        var name = store.get("llu.patientName", "")
        if pid.isEmpty || now - pidAt > LibreLinkUp.PATIENT_REFRESH_S {
            guard let list = Json.arr(try await getJson("/llu/connections"), "data"), !list.isEmpty else { throw GlucoError(LibreLinkUp.MSG_NO_PATIENT) }
            let elegido = store.get("llu.elegido", "")
            var chosen: JObj? = nil
            if !elegido.isEmpty { chosen = list.compactMap { Json.obj($0) }.first { Json.str($0, "patientId") == elegido } }
            if chosen == nil { chosen = list.compactMap { Json.obj($0) }.first { Json.obj($0, "glucoseMeasurement") != nil } }
            if chosen == nil { chosen = Json.obj(list[0]) }
            guard let p = Json.str(chosen, "patientId"), !p.isEmpty else { throw GlucoError(LibreLinkUp.MSG_NO_PATIENT) }
            guard LibreLinkUp.pidValido(p) else { throw GlucoError("Identificador de paciente inválido.") }
            pid = p
            name = LibreLinkUp.fullName(chosen)
            fallbackMeas = Json.obj(chosen, "glucoseMeasurement")
            store.put("llu.patient", pid)
            store.put("llu.patientAt", String(now))
            store.put("llu.patientName", name)
        }
        guard LibreLinkUp.pidValido(pid) else { throw GlucoError("Identificador de paciente inválido.") }
        let graph = try await getJson("/llu/connections/\(pid)/graph")
        let data = Json.obj(graph, "data")
        let conn = Json.obj(data, "connection")
        let meas = Json.obj(conn, "glucoseMeasurement") ?? fallbackMeas
        let n2 = LibreLinkUp.fullName(conn)
        if !n2.isEmpty { name = n2 }

        var r = Reading()
        r.source = "llu"
        r.patient = name
        r.fetchedAt = now
        for o in Json.arr(data, "graphData") ?? [] {
            let g = Json.obj(o)
            if let v = Reading.mgdlFrom(g), let t = LibreLinkUp.timeOf(g, tz, now) { r.history.append(Punto(t, Int64(v))) }
        }
        guard let m = meas else { throw GlucoError("LibreLinkUp no tiene lecturas del paciente todavía.") }
        guard let v = Reading.mgdlFrom(m) else { throw GlucoError("La lectura de LibreLinkUp no trae un valor válido.") }
        r.mgdl = v
        r.trend = Trend.fromLibre(Json.num(m, "TrendArrow"))
        r.sensorStart = LibreLinkUp.sensorStartOf(data, conn, now)
        r.time = LibreLinkUp.timeOf(m, tz, now)
        if let t = r.time { r.history.append(Punto(t, Int64(v))) }
        r.normalizeHistory()
        r.ok = true
        return r
    }

    static let DESFASE_MIN_S: Int64 = -12 * 3600, DESFASE_MAX_S: Int64 = 14 * 3600

    /// Hora de una medición (ver LibreLinkUp.timeOf en Android: FactoryTimestamp manda).
    public static func timeOf(_ m: JObj?, _ tz: TimeZone, _ now: Int64) -> Int64? {
        guard let m = m else { return nil }
        let fac = Json.str(m, "FactoryTimestamp"), loc = Json.str(m, "Timestamp")
        if let f = fac, !f.trimmingCharacters(in: .whitespaces).isEmpty {
            guard let t = LluTime.parseUtc(f) else { return nil }
            if let l = LluTime.parseUtc(loc) {
                let d = l - t
                if d < DESFASE_MIN_S || d > DESFASE_MAX_S { return nil }
                let resto = ((d % 900) + 900) % 900
                if resto > 120 && resto < 780 { return nil }
            }
            return t
        }
        guard let t = LluTime.parse(loc, tz), t <= now else { return nil }
        return t
    }

    public static func sensorStartOf(_ data: JObj?, _ conn: JObj?, _ now: Int64) -> Int64? {
        if let t = Reading.sensorStartValido(Json.num(Json.obj(conn, "sensor"), "a"), now) { return t }
        var mejor: Int64?
        for o in Json.arr(data, "activeSensors") ?? [] {
            if let a = Reading.sensorStartValido(Json.num(Json.obj(Json.obj(o), "sensor"), "a"), now), mejor == nil || a > mejor! { mejor = a }
        }
        return mejor
    }

    static func fullName(_ c: JObj?) -> String {
        guard let c = c else { return "" }
        let s = ((Json.str(c, "firstName") ?? "") + " " + (Json.str(c, "lastName") ?? "")).trimmingCharacters(in: .whitespaces)
        return s.count > 40 ? String(s.prefix(40)) : s
    }
}
