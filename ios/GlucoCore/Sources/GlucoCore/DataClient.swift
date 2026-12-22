import Foundation

/// Estado compartido de la caché, protegido con un candado (se puede olvidar sin esperar a la red).
public final class EstadoCache {
    private let lock = NSLock()
    var cache: Reading?, cacheKey: String?, cacheAt: Int64 = 0
    var lastGood: Reading?, lastGoodKey: String?
    var ultimaBuena: Reading?
    /// Sube con cada olvidar(): lo que llegue de una consulta empezada antes se descarta.
    var generacion = 0

    func conCandado<T>(_ f: () -> T) -> T { lock.lock(); defer { lock.unlock() }; return f() }

    public func olvidar() {
        conCandado { cache = nil; cacheKey = nil; lastGood = nil; lastGoodKey = nil; ultimaBuena = nil; generacion += 1 }
    }

    public func invalidar() { conCandado { cache = nil; cacheKey = nil } }

    public var ultima: Reading? { conCandado { ultimaBuena } }
}

/// Punto único para pedir lecturas (como DataClient.java):
/// - caché de ~45 s; varios pedidos simultáneos comparten una sola consulta real;
/// - conserva la última lectura válida si falla la red (la interfaz decide si ya está vieja).
public actor DataClient {
    public static let CACHE_S: Int64 = 45, FORCE_MIN_S: Int64 = 15
    public static let PLAZO_CONSULTA_S: TimeInterval = 25

    nonisolated let http: Transporte
    nonisolated let sesion: KeyValue
    nonisolated let reloj: @Sendable () -> Int64
    nonisolated let zona: @Sendable () -> TimeZone
    nonisolated public let estado = EstadoCache()
    nonisolated public let historial: Historial?
    /// Aviso después de cada consulta real (widgets), con la identidad de la cuenta/persona consultada.
    nonisolated(unsafe) public var escucha: ((Reading, String) -> Void)?
    private var enCurso: (clave: String, gen: Int, tarea: Task<Reading, Never>)?
    public private(set) var realFetches = 0

    public init(http: Transporte, sesion: KeyValue, historial: Historial?,
                reloj: @escaping @Sendable () -> Int64 = { Int64(Date().timeIntervalSince1970) },
                zona: @escaping @Sendable () -> TimeZone = { TimeZone.current }) {
        self.http = http
        self.sesion = sesion
        self.historial = historial
        self.reloj = reloj
        self.zona = zona
    }

    nonisolated public func now() -> Int64 { reloj() }

    public func read(_ cfg: Settings, force: Bool) async -> Reading {
        // Si mientras tanto se cambió de persona (olvidar), se vuelve a consultar: nunca se entrega
        // ni se guarda la lectura de la persona anterior.
        var ultimo = Reading()
        for _ in 0..<3 {
            if let r = await leerUnaVez(cfg, force: force) { return r }
            ultimo.ok = false; ultimo.error = "Se cambió la cuenta; reintentando."; ultimo.fetchedAt = reloj()
        }
        return ultimo
    }

    private func leerUnaVez(_ cfg: Settings, force: Bool) async -> Reading? {
        let now = reloj()
        let key = cfg.fingerprint()
        let gen = estado.conCandado { estado.generacion }
        let enCache: Reading? = estado.conCandado {
            guard let c = estado.cache, estado.cacheKey == key else { return nil }
            let age = now - estado.cacheAt
            guard age >= 0 && age < DataClient.CACHE_S && (!force || age < DataClient.FORCE_MIN_S) else { return nil }
            var r = c; r.cached = true
            return r
        }
        if let c = enCache { return c }
        if let e = enCurso, e.clave == key, e.gen == gen {     // una sola consulta real a la vez
            let r = await e.tarea.value
            return estado.conCandado { estado.generacion } == gen ? r : nil
        }
        let ident = identidadHistorial(cfg)
        let tarea = Task { await self.fetchNow(cfg, now) }
        enCurso = (key, gen, tarea)
        realFetches += 1
        var r = await tarea.value
        if let e = enCurso, e.clave == key, e.gen == gen { enCurso = nil }
        let tomado = estado.conCandado { () -> Reading? in
            guard estado.generacion == gen else { return nil }
            if r.ok {
                estado.lastGood = r; estado.lastGoodKey = key
            } else if let lg = estado.lastGood, estado.lastGoodKey == key {
                var m = lg
                m.ok = false; m.error = r.error; m.fetchedAt = now
                r = m
            }
            estado.cache = r; estado.cacheKey = key; estado.cacheAt = now
            if r.ok { estado.ultimaBuena = r }
            return r
        }
        guard let t = tomado else { return nil }
        if t.ok, let h = historial { h.agregar(ident, t, now) }
        escucha?(t, ident)
        return t
    }

    /// Prueba una configuración sin usar la caché. Si funciona, queda en caché.
    public func test(_ cfg: Settings) async -> Reading {
        let now = reloj()
        let r = await fetchNow(cfg, now)
        if r.ok {
            let key = cfg.fingerprint()
            estado.conCandado { estado.cache = r; estado.cacheKey = key; estado.cacheAt = now; estado.lastGood = r; estado.lastGoodKey = key }
        }
        return r
    }

    /// Cuenta y, con LibreLinkUp, la persona mostrada.
    nonisolated public func identidadHistorial(_ cfg: Settings) -> String {
        let id = cfg.identidad()
        return cfg.source == "llu" ? id + "|" + sesion.get("llu.patient", "") : id
    }

    /// Lee otra fuente (una persona de Familia) sin tocar la caché ni el historial.
    nonisolated public func leerOtra(_ cfg: Settings) async -> Reading { await fetchNow(cfg, reloj()) }

    public func familiaLlu(_ cfg: Settings) async throws -> [LibreLinkUp.Persona] {
        try await LibreLinkUp(ConPlazo(http, segundos: DataClient.PLAZO_CONSULTA_S), sesion).family(cfg, reloj(), zonaDe(cfg))
    }

    nonisolated public func elegirLlu(_ pid: String) throws {
        try LibreLinkUp.elegir(sesion, pid, reloj())
        estado.olvidar()
        historial?.borrar()
    }

    nonisolated public func olvidar() { estado.olvidar() }

    nonisolated func zonaDe(_ cfg: Settings) -> TimeZone {
        if !cfg.timezone.isEmpty, let tz = TimeZone(identifier: cfg.timezone) { return tz }
        return zona()
    }

    nonisolated func fetchNow(_ cfg: Settings, _ now: Int64) async -> Reading {
        let src = cfg.source
        var r: Reading
        do {
            if let falta = cfg.missingForSource() { throw GlucoError(falta) }
            let t = ConPlazo(http, segundos: DataClient.PLAZO_CONSULTA_S)
            switch src {
            case "demo":
                r = Demo.generate(cfg.demoScenario, now)
            case "llu":
                r = try await LibreLinkUp(t, sesion).fetch(cfg, now, zonaDe(cfg))
            default:
                let ns = Nightscout(t)
                r = try await ns.fetch(cfg, now)
                do { try await ns.fetchDeviceStatus(cfg, &r, now) } catch {
                    r.iob = nil; r.cob = nil; r.reservoir = nil; r.pumpBattery = nil; r.pumpAt = nil
                }
            }
        } catch let e as GlucoError {
            r = Reading.failure(src, e.mensaje, now)
        } catch let e as ErrorRed {
            switch e {
            case .sinConexion: r = Reading.failure(src, "Sin conexión: no se encontró el servidor. Se reintentará.", now)
            case .plazo: r = Reading.failure(src, "El servidor tardó demasiado en responder. Se reintentará.", now)
            case .certificado: r = Reading.failure(src, "No se pudo establecer una conexión segura (certificado).", now)
            case .tokenPorHttp: r = Reading.failure(src, Nightscout.MSG_HTTP_TOKEN, now)
            default: r = Reading.failure(src, "Error de red. Se reintentará.", now)
            }
        } catch {
            r = Reading.failure(src, "Error de red. Se reintentará.", now)
        }
        if r.ok && !cfg.patientName.isEmpty { r.patient = cfg.patientName }
        return r
    }
}
