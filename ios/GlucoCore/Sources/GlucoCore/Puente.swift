import Foundation

/// Dónde guarda cada cosa la app (en el iPhone: Llavero para lo sensible, archivos protegidos y UserDefaults).
public struct Almacenes {
    public let config: KeyValue      // ajustes sin secretos
    public let secretos: KeyValue    // correo, contraseña, dirección y token (Llavero)
    public let sesion: KeyValue      // sesión de LibreLinkUp (Llavero)
    public let estado: KeyValue      // preferencias de la interfaz (ui.*)
    public let historial: KeyValue   // historial guardado (archivo protegido)
    public let familia: KeyValue     // personas extra con sus tokens (Llavero)
    public init(config: KeyValue, secretos: KeyValue, sesion: KeyValue, estado: KeyValue, historial: KeyValue, familia: KeyValue) {
        self.config = config; self.secretos = secretos; self.sesion = sesion
        self.estado = estado; self.historial = historial; self.familia = familia
    }
}

/// Puente entre la interfaz (web/datos.js) y el código nativo: mismos métodos y el mismo JSON
/// que JsBridge.java. Independiente de WebKit para poder probarlo; la app solo lo conecta.
public final class Puente {
    public static let VERSION = "2.5.1"

    let alm: Almacenes
    public let datos: DataClient
    public let historial: Historial
    public let familia: Familia
    /// Responde una llamada asíncrona: id y JSON (la app lo pasa a GVNativo.resolver).
    let resolver: (String, String) -> Void
    /// Datos del equipo que solo conoce la app (pantalla, modo oscuro del sistema…).
    let infoEquipo: () -> JObj
    /// Algo cambió para los widgets (lectura nueva, otra cuenta, otra persona).
    let avisarWidgets: () -> Void

    public init(almacenes: Almacenes, http: Transporte, resolver: @escaping (String, String) -> Void,
                infoEquipo: @escaping () -> JObj = { [:] }, avisarWidgets: @escaping () -> Void = {},
                reloj: @escaping @Sendable () -> Int64 = { Int64(Date().timeIntervalSince1970) }) {
        alm = almacenes
        historial = Historial(almacenes.historial)
        familia = Familia(almacenes.familia)
        datos = DataClient(http: http, sesion: almacenes.sesion, historial: historial, reloj: reloj)
        self.resolver = resolver
        self.infoEquipo = infoEquipo
        self.avisarWidgets = avisarWidgets
    }

    public func ajustes() -> Settings { Settings.load(alm.config, secretos: alm.secretos) }

    static func ok() -> String { "{\"ok\":true}" }
    static func err(_ m: String) -> String { Json.write(["ok": false, "error": m] as JObj) }

    /// Métodos que responden después con resolver(id, json): el último argumento es el id.
    public static let ASINCRONOS: Set<String> = ["requestReading", "testConfig", "checkUpdate", "getFamily", "chooseFamily"]

    /// Llamada desde la interfaz. Devuelve el texto para un método síncrono (nil = sin valor).
    public func llamar(_ metodo: String, _ a: [Any]) -> String? {
        func s(_ i: Int) -> String? { i < a.count ? (a[i] as? String) : nil }
        func b(_ i: Int) -> Bool { i < a.count ? ((a[i] as? Bool) ?? Json.bool(["v": a[i]], "v")) : false }
        func n(_ i: Int) -> Int { i < a.count ? (Json.entero(Json.numero(a[i])) ?? 0) : 0 }
        if Puente.ASINCRONOS.contains(metodo) {
            guard let id = a.last as? String, Puente.idValido(id) else { return nil }
            switch metodo {
            case "requestReading": pedirLectura(b(0), id)
            case "testConfig": probar(s(0), id)
            case "getFamily": leerFamilia(id)
            case "chooseFamily": elegirFamilia(s(0), id)
            default: resolver(id, Json.write(["estado": "omitida"] as JObj))   // checkUpdate: la App Store actualiza
            }
            return nil
        }
        switch metodo {
        case "getPlatform": return Json.write(plataforma())
        case "getConfig": return Json.write(ajustes().toPublicMap())
        case "saveConfig": return guardar(s(0))
        case "forgetAccount": return olvidarCuenta()
        case "uiGet": return uiGet(s(0))
        case "uiSet": uiSet(s(0), s(1)); return nil
        case "setNotification", "openInstallSettings", "previewFloating": return "false"
        case "finishFirstUse": return "nada"
        case "getUpdateState", "getAlertState": return "{}"
        case "getHistory": return leerHistorial(n(0))
        case "listFamily": return listaFamilia()
        case "addFamily":
            do { try familia.agregar(s(0), s(1), s(2)); return Puente.ok() } catch let e as GlucoError { return Puente.err(e.mensaje) } catch { return Puente.err("No se pudo agregar.") }
        case "removeFamily": familia.quitar(n(0)); return nil
        case "getHistoryState": return "{\"activo\":\(historial.activo())}"
        case "setHistoryEnabled": historial.activar(b(0)); return nil
        case "clearHistory": historial.borrar(); return nil
        default: return nil   // miniatura, ventana flotante, sonidos, salir…: no existen en iPhone
        }
    }

    private static let reId = try! NSRegularExpression(pattern: "^p[0-9]{1,9}$")
    private static let reClave = try! NSRegularExpression(pattern: "^[a-zA-Z0-9_.-]{1,40}$")
    static func idValido(_ id: String) -> Bool { Json.coincide(reId, id) }

    public func plataforma() -> JObj {
        var m: JObj = ["platform": "ios", "version": Puente.VERSION, "isTv": false, "pip": false, "pipFeature": false,
                       "miniMode": "ninguno", "overlayPermission": false, "notifSupported": false, "notifEnabled": false,
                       "autoMini": false, "canExit": false, "inPip": false, "secretsLost": false, "ringtonePicker": false,
                       "screenOffAlerts": false, "alerts": false, "floating": false, "updateMode": "auto"]
        for (k, v) in infoEquipo() { m[k] = v }
        return m
    }

    func guardar(_ json: String?) -> String {
        do {
            let cur = ajustes()
            let next = try cur.merged(Json.obj(Json.parse(json)))
            if let falta = next.missingForSource() { return Puente.err(falta) }
            let otraCuenta = cur.source != next.source || cur.lluEmail.lowercased() != next.lluEmail.lowercased()
                || cur.lluRegion != next.lluRegion || cur.lluPassword != next.lluPassword
                || cur.nsUrl != next.nsUrl || cur.nsToken != next.nsToken
            next.save(alm.config, secretos: alm.secretos)
            if otraCuenta { borrarSesion() }
            avisarWidgets()
            return Json.write(["ok": true, "config": next.toPublicMap()] as JObj)
        } catch let e as GlucoError {
            return Puente.err(e.mensaje)
        } catch {
            return Puente.err("No se pudo guardar.")
        }
    }

    func borrarSesion() {
        for k in ["llu.token", "llu.expires", "llu.account", "llu.server", "llu.owner", "llu.patient", "llu.patientAt",
                  "llu.patientName", "llu.elegido", "llu.version", "llu.sal"] { alm.sesion.remove(k) }
        datos.olvidar()
    }

    /// «Olvidar cuenta»: borra credenciales, sesión, historial y Familia; conserva apariencia.
    func olvidarCuenta() -> String {
        let s = ajustes()
        s.source = ""; s.lluEmail = ""; s.lluPassword = ""; s.lluRegion = "auto"
        s.nsUrl = ""; s.nsToken = ""; s.patientName = ""
        for k in Settings.SECRETOS { alm.secretos.remove(k) }
        s.save(alm.config, secretos: alm.secretos)
        for k in Settings.SECRETOS { alm.secretos.remove(k) }   // vacíos: que no quede ni la clave
        borrarSesion()
        historial.borrar()
        familia.borrarTodo()
        avisarWidgets()
        return Json.write(["ok": true, "config": s.toPublicMap()] as JObj)
    }

    func uiGet(_ k: String?) -> String? {
        guard let k = k, Json.coincide(Puente.reClave, k) else { return nil }
        return alm.estado.get("ui." + k)
    }

    func uiSet(_ k: String?, _ v: String?) {
        guard let k = k, Json.coincide(Puente.reClave, k) else { return }
        if let v = v, v.count > 2000 { return }
        if let v = v { alm.estado.put("ui." + k, v) } else { alm.estado.remove("ui." + k) }
    }

    func leerHistorial(_ horas: Int) -> String {
        let h = Int64(max(1, min(50, horas)))
        let ahora = datos.now()
        return Json.write(historial.mapa(ahora - h * 3600, ahora - 3 * 86400))
    }

    func listaFamilia() -> String {
        Json.write(familia.lista().map { ["nombre": $0.nombre, "url": $0.url, "hasToken": !$0.token.isEmpty] as JObj })
    }

    // MARK: - asíncronos

    /// Pedidos de lectura en espera, por configuración: los que llegan con la misma configuración
    /// comparten la consulta en curso; con otra (recién guardada) se hace una consulta aparte.
    private var pendientes: [String: [String]] = [:]
    private let lock = NSLock()

    private func conCandado<T>(_ f: () -> T) -> T { lock.lock(); defer { lock.unlock() }; return f() }

    func pedirLectura(_ forzar: Bool, _ id: String) {
        let s = ajustes()
        let clave = s.fingerprint()
        let nueva = conCandado { () -> Bool in
            if pendientes[clave] != nil { pendientes[clave]!.append(id); return false }
            pendientes[clave] = [id]
            return true
        }
        if !nueva { return }         // se responde con el resultado de la consulta en curso
        Task {
            let r = await datos.read(s, force: forzar)
            let json = r.toJson(datos.now(), s.staleMin)
            let ids = conCandado { pendientes.removeValue(forKey: clave) ?? [] }
            for i in ids { resolver(i, json) }
            avisarWidgets()
        }
    }

    func probar(_ json: String?, _ id: String) {
        Task {
            do {
                let s = try ajustes().merged(Json.obj(Json.parse(json)))
                if let falta = s.missingForSource() { resolver(id, Puente.err(falta)); return }
                let r = await datos.test(s)
                resolver(id, r.toJson(datos.now(), s.staleMin))
            } catch let e as GlucoError {
                resolver(id, Puente.err(e.mensaje))
            } catch {
                resolver(id, Puente.err("Error inesperado al probar la conexión."))
            }
        }
    }

    /// Familia: solo las últimas 3 h y como mucho 36 puntos por persona (como JsBridge.recortarHistoria).
    static func recortarHistoria(_ m: inout JObj, _ now: Int64) {
        let rec = (m["history"] as? [JObj] ?? []).filter { (Json.num($0, "t") ?? 0) >= Double(now - 3 * 3600) }
        let paso = max(1, (rec.count + 35) / 36)
        var out: [JObj] = []
        var i = rec.count - 1
        while i >= 0 { out.insert(rec[i], at: 0); i -= paso }
        m["history"] = out
    }

    func leerFamilia(_ id: String) {
        Task {
            let s = ajustes()
            let now = datos.now()
            var out: [JObj] = []
            var aviso: Any = NSNull()
            if s.source == "llu" && s.missingForSource() == nil {
                let actual = alm.sesion.get("llu.patient", "")
                do {
                    for var p in try await datos.familiaLlu(s) {
                        let principal = p.id == actual
                        if principal && !s.patientName.isEmpty { p.r.patient = s.patientName }
                        var m = p.r.toMap(now, s.staleMin)
                        Puente.recortarHistoria(&m, now)
                        m["id"] = p.id
                        m["principal"] = principal
                        out.append(m)
                    }
                } catch let e as GlucoError {
                    aviso = e.mensaje
                } catch {
                    aviso = "No se pudo leer la lista de LibreLinkUp. Se reintentará."
                }
            } else if s.missingForSource() == nil {
                var m = await datos.read(s, force: false).toMap(now, s.staleMin)
                Puente.recortarHistoria(&m, now)
                m["principal"] = true
                out.append(m)
            }
            for (i, p) in familia.lista().enumerated() {
                let t = Settings()
                t.source = "ns"; t.nsUrl = p.url; t.nsToken = p.token
                var r = await datos.leerOtra(t)
                r.patient = p.nombre
                var m = r.toMap(now, Settings.staleDefault("ns"))
                Puente.recortarHistoria(&m, now)
                m["extra"] = i
                out.append(m)
            }
            resolver(id, Json.write(["ok": true, "personas": out, "aviso": aviso] as JObj))
        }
    }

    func elegirFamilia(_ pid: String?, _ id: String) {
        Task {
            do {
                let s = ajustes()
                guard s.source == "llu" else { throw GlucoError("Solo con LibreLinkUp.") }
                if pid == nil || pid == alm.sesion.get("llu.patient", "") { resolver(id, Puente.ok()); return }
                if !s.patientName.isEmpty {
                    s.patientName = ""
                    s.save(alm.config, secretos: alm.secretos)
                }
                try datos.elegirLlu(pid!)
                avisarWidgets()
                resolver(id, Puente.ok())
            } catch let e as GlucoError {
                resolver(id, Puente.err(e.mensaje))
            } catch {
                resolver(id, Puente.err("No se pudo elegir a esa persona."))
            }
        }
    }
}
