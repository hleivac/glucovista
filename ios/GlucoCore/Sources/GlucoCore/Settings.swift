import Foundation

/// Configuración de GlucoVista: mismo esquema y mismas reglas que Settings.java.
/// Los secretos (contraseña de LibreLinkUp, token de Nightscout) nunca vuelven a la interfaz:
/// se envía MASK y, al guardar, MASK o vacío significan «no cambiar».
public final class Settings {
    public static let MASK = "********"
    public static let SOURCES = ["llu", "ns", "demo"]
    public static let REGIONS = ["auto", "us", "eu", "eu2", "de", "fr", "jp", "ap", "au", "ae", "ca", "la"]
    public static let SCENARIOS = ["rango", "baja", "urgbaja", "alta", "urgalta", "sindatos", "ciclo"]
    public static let NIGHT = ["off", "on", "auto"]
    public static let MODES = ["oscuro", "claro", "auto"]
    public static let STYLES = ["material", "ios", "aurora", "instrumento", "capas", "curva", "brisa"]
    public static let PALETTES = ["estandar", "daltonismo", "pastel", "personalizada"]
    public static let SIZES = ["auto", "grande", "enorme"]
    public static let FLOAT_SIZES = ["pequeno", "mediano", "grande"]
    public static let FLOAT_POS = ["ar-izq", "ar-cen", "ar-der", "ab-izq", "ab-cen", "ab-der"]
    public static let UNITS = ["mgdl", "mmol"]
    public static let SOUNDS = ["insistente", "suave", "campana", "caida", "aviso", "sistema"]
    public static let ALERTAS = ["ub", "b", "a", "ua", "sindatos", "caida"]
    public static let DEFAULT_CUSTOM = "#FF4D6A,#FF9F45,#3DDC97,#FFD84D,#C48BFF"
    static let DESPL_AUTO = -1, DESPL_MAX = 250, OPACIDAD_MIN = 40, OPACIDAD_MAX = 100, OPACIDAD_DEF = 72

    /// Claves guardadas en el Llavero (nunca en UserDefaults).
    public static let SECRETOS = ["lluPassword", "nsToken", "lluEmail", "nsUrl"]

    public var source = ""
    public var lluEmail = "", lluPassword = "", lluRegion = "auto"
    public var nsUrl = "", nsToken = ""
    public var patientName = ""
    public var urgLow = 55, low = 70, high = 180, urgHigh = 250
    public var staleMin = 5
    public var staleMinSet = false
    public var nightMode = "off", nightFrom = "22:00", nightTo = "07:00"
    public var nightLevel = 60
    public var demoScenario = "rango"
    public var timezone = ""
    public var burnIn = true
    public var openOnBoot = false
    public var appearanceMode = "oscuro", lightFrom = "07:00", lightTo = "20:00"
    public var style = "brisa", palette = "estandar", customColors = DEFAULT_CUSTOM
    public var highContrast = false
    public var numberSize = "auto", units = "mgdl"
    public var floatSize = "mediano", floatPos = "ar-izq"
    public var floatPosSet = false
    public var floatDx = -1, floatDy = -1
    public var floatOpacity = 72
    /// Instalación nueva: urgente baja y sin datos (desde la 2.6).
    public var alertOn = [true, false, false, false, true, false]
    /// Lo que traían de fábrica las versiones anteriores (ver Settings.java).
    static let ALERT_ON_ANTES = [true, false, false, false, false, false]
    public var alertSound = ["insistente", "suave", "suave", "insistente", "campana", "caida"]
    public var alertRepeat = [5, 30, 30, 30, 30, 30]
    public var alertNoDataMin = 20, alertVolume = 80
    public var alertQuiet = false, alertScreenOff = false
    public var alertQuietFrom = "23:00", alertQuietTo = "07:00", alertSystemUri = ""

    public init() {}

    public static func load(_ kv: KeyValue) -> Settings {
        let s = Settings()
        s.source = kv.get("source", "")
        s.lluEmail = kv.get("lluEmail", "")
        s.lluPassword = kv.get("lluPassword", "")
        s.lluRegion = kv.get("lluRegion", "auto")
        s.nsUrl = kv.get("nsUrl", "")
        s.nsToken = kv.get("nsToken", "")
        s.patientName = kv.get("patientName", "")
        s.urgLow = intOf(kv.get("urgLow"), 55)
        s.low = intOf(kv.get("low"), 70)
        s.high = intOf(kv.get("high"), 180)
        s.urgHigh = intOf(kv.get("urgHigh"), 250)
        let sm = kv.get("staleMin"), smSet = kv.get("staleMinSet")
        s.staleMin = max(1, min(60, intOf(sm, 5)))
        s.staleMinSet = smSet != nil ? smSet == "true" : sm != nil
        if !s.staleMinSet { s.staleMin = staleDefault(s.source) }
        s.nightMode = kv.get("nightMode", "off")
        s.nightFrom = kv.get("nightFrom", "22:00")
        s.nightTo = kv.get("nightTo", "07:00")
        s.nightLevel = intOf(kv.get("nightLevel"), 60)
        s.demoScenario = kv.get("demoScenario", "rango")
        s.timezone = kv.get("timezone", "")
        s.burnIn = kv.get("burnIn", "1") != "0"
        s.openOnBoot = kv.get("openOnBoot", "0") == "1"
        s.appearanceMode = oneOf(kv.get("appearanceMode"), MODES, "oscuro")
        s.lightFrom = kv.get("lightFrom", "07:00")
        s.lightTo = kv.get("lightTo", "20:00")
        s.style = oneOf(kv.get("style"), STYLES, "brisa")
        s.palette = oneOf(kv.get("palette"), PALETTES, "estandar")
        s.customColors = Apariencia.normalizarColores(kv.get("customColors", DEFAULT_CUSTOM)) ?? DEFAULT_CUSTOM
        s.highContrast = kv.get("highContrast", "0") == "1"
        s.numberSize = oneOf(kv.get("numberSize"), SIZES, "auto")
        s.floatSize = oneOf(kv.get("floatSize"), FLOAT_SIZES, "mediano")
        s.floatPosSet = kv.get("floatPosSet") == "true"
        s.floatPos = oneOf(kv.get("floatPos"), FLOAT_POS, "ar-izq")
        if !s.floatPosSet && s.floatPos == "ar-der" { s.floatPos = "ar-izq" }
        s.floatDx = despl(intOf(kv.get("floatDx"), DESPL_AUTO))
        s.floatDy = despl(intOf(kv.get("floatDy"), DESPL_AUTO))
        s.floatOpacity = max(OPACIDAD_MIN, min(OPACIDAD_MAX, intOf(kv.get("floatOpacity"), OPACIDAD_DEF)))
        s.units = oneOf(kv.get("units"), UNITS, "mgdl")
        let previa = kv.get("source") != nil
        for i in 0..<6 {
            let t = ALERTAS[i]
            let def = previa ? ALERT_ON_ANTES[i] : s.alertOn[i]
            s.alertOn[i] = kv.get("alert.\(t).on", def ? "1" : "0") == "1"
            s.alertSound[i] = oneOf(kv.get("alert.\(t).sound"), SOUNDS, s.alertSound[i])
            s.alertRepeat[i] = max(5, min(240, intOf(kv.get("alert.\(t).repeat"), s.alertRepeat[i])))
        }
        s.alertNoDataMin = max(10, min(120, intOf(kv.get("alertNoDataMin"), 20)))
        s.alertVolume = max(0, min(100, intOf(kv.get("alertVolume"), 80)))
        s.alertQuiet = kv.get("alertQuiet", "0") == "1"
        s.alertScreenOff = kv.get("alertScreenOff", "0") == "1"
        s.alertQuietFrom = kv.get("alertQuietFrom", "23:00")
        s.alertQuietTo = kv.get("alertQuietTo", "07:00")
        s.alertSystemUri = kv.get("alertSystemUri", "")
        return s
    }

    /// Guarda. Los secretos van al almacén `secretos` (Llavero); el resto a `kv`.
    public func save(_ kv: KeyValue, secretos: KeyValue? = nil) {
        let sk = secretos ?? kv
        func pon(_ k: String, _ v: String) { (Settings.SECRETOS.contains(k) ? sk : kv).put(k, v) }
        pon("source", source)
        pon("lluEmail", lluEmail)
        pon("lluPassword", lluPassword)
        pon("lluRegion", lluRegion)
        pon("nsUrl", nsUrl)
        pon("nsToken", nsToken)
        pon("patientName", patientName)
        pon("urgLow", String(urgLow)); pon("low", String(low)); pon("high", String(high)); pon("urgHigh", String(urgHigh))
        pon("staleMin", String(staleMin)); pon("staleMinSet", String(staleMinSet))
        pon("nightMode", nightMode); pon("nightFrom", nightFrom); pon("nightTo", nightTo); pon("nightLevel", String(nightLevel))
        pon("demoScenario", demoScenario); pon("timezone", timezone)
        pon("burnIn", burnIn ? "1" : "0"); pon("openOnBoot", openOnBoot ? "1" : "0")
        pon("appearanceMode", appearanceMode); pon("lightFrom", lightFrom); pon("lightTo", lightTo)
        pon("style", style); pon("palette", palette); pon("customColors", customColors)
        pon("highContrast", highContrast ? "1" : "0"); pon("numberSize", numberSize)
        pon("floatSize", floatSize); pon("floatPos", floatPos); pon("floatPosSet", String(floatPosSet))
        pon("floatDx", String(floatDx)); pon("floatDy", String(floatDy)); pon("floatOpacity", String(floatOpacity))
        pon("units", units)
        for i in 0..<6 {
            let t = Settings.ALERTAS[i]
            pon("alert.\(t).on", alertOn[i] ? "1" : "0")
            pon("alert.\(t).sound", alertSound[i])
            pon("alert.\(t).repeat", String(alertRepeat[i]))
        }
        pon("alertNoDataMin", String(alertNoDataMin)); pon("alertVolume", String(alertVolume))
        pon("alertQuiet", alertQuiet ? "1" : "0"); pon("alertScreenOff", alertScreenOff ? "1" : "0")
        pon("alertQuietFrom", alertQuietFrom); pon("alertQuietTo", alertQuietTo); pon("alertSystemUri", alertSystemUri)
    }

    /// Carga combinando el almacén normal y el de secretos (Llavero).
    public static func load(_ kv: KeyValue, secretos: KeyValue) -> Settings {
        load(Combinado(kv, secretos))
    }

    public func copy() -> Settings {
        let m = MemoriaKV()
        save(m)
        let s = Settings.load(m)
        s.staleMinSet = staleMinSet; s.staleMin = staleMin
        s.floatPos = floatPos
        return s
    }

    public func toPublicMap() -> JObj {
        var m = JObj()
        m["configured"] = Settings.SOURCES.contains(source)
        m["source"] = source
        m["lluEmail"] = lluEmail
        m["lluPassword"] = lluPassword.isEmpty ? "" : Settings.MASK
        m["hasLluPassword"] = !lluPassword.isEmpty
        m["lluRegion"] = lluRegion
        m["nsUrl"] = nsUrl
        m["nsToken"] = nsToken.isEmpty ? "" : Settings.MASK
        m["hasNsToken"] = !nsToken.isEmpty
        m["patientName"] = patientName
        m["urgLow"] = urgLow; m["low"] = low; m["high"] = high; m["urgHigh"] = urgHigh
        m["staleMin"] = staleMin; m["staleMinSet"] = staleMinSet
        m["nightMode"] = nightMode; m["nightFrom"] = nightFrom; m["nightTo"] = nightTo; m["nightLevel"] = nightLevel
        m["demoScenario"] = demoScenario; m["timezone"] = timezone
        m["burnIn"] = burnIn; m["openOnBoot"] = openOnBoot
        m["appearanceMode"] = appearanceMode; m["lightFrom"] = lightFrom; m["lightTo"] = lightTo
        m["style"] = style; m["palette"] = palette; m["customColors"] = customColors
        m["highContrast"] = highContrast; m["numberSize"] = numberSize
        m["floatSize"] = floatSize; m["floatPos"] = floatPos; m["floatPosSet"] = floatPosSet
        m["floatDx"] = floatDx; m["floatDy"] = floatDy; m["floatOpacity"] = floatOpacity
        m["units"] = units
        var al = JObj()
        for i in 0..<6 { al[Settings.ALERTAS[i]] = ["on": alertOn[i], "sound": alertSound[i], "repeat": alertRepeat[i]] as JObj }
        m["alerts"] = al
        m["alertNoDataMin"] = alertNoDataMin; m["alertVolume"] = alertVolume
        m["alertQuiet"] = alertQuiet; m["alertQuietFrom"] = alertQuietFrom; m["alertQuietTo"] = alertQuietTo
        m["alertScreenOff"] = alertScreenOff; m["hasSystemSound"] = !alertSystemUri.isEmpty
        m["secretLost"] = false
        return m
    }

    /// Aplica los cambios de la interfaz sobre una copia. Lanza GlucoError con el problema.
    public func merged(_ entrada: JObj?) throws -> Settings {
        guard let inp = entrada else { throw GlucoError("Configuración inválida") }
        let s = copy()
        func tiene(_ k: String) -> Bool { inp[k] != nil }
        if tiene("source") {
            let v = Settings.trim(Json.str(inp, "source"))
            guard Settings.SOURCES.contains(v) else { throw GlucoError("Elige una fuente de datos") }
            s.source = v
        }
        var claveNueva = false, tokenNuevo = false
        if tiene("lluEmail") { s.lluEmail = Settings.limit(Settings.trim(Json.str(inp, "lluEmail")), 200) }
        if tiene("lluPassword"), let v = Json.str(inp, "lluPassword"), !v.isEmpty, v != Settings.MASK {
            s.lluPassword = Settings.limit(v, 200); claveNueva = true
        }
        if tiene("lluRegion") {
            var v = Settings.trim(Json.str(inp, "lluRegion")).lowercased()
            if v == "global" || v.isEmpty { v = "auto" }
            guard Settings.REGIONS.contains(v) else { throw GlucoError("Región de LibreLinkUp desconocida") }
            s.lluRegion = v
        }
        if tiene("nsUrl") { s.nsUrl = Settings.limit(Settings.trim(Json.str(inp, "nsUrl")), 300) }
        if tiene("nsToken") {
            if let v0 = Json.str(inp, "nsToken"), v0 != Settings.MASK {
                let v = v0.trimmingCharacters(in: .whitespacesAndNewlines)
                if !v.isEmpty { s.nsToken = Settings.limit(v, 200); tokenNuevo = true }
            }
            if Json.bool(inp, "clearNsToken") { s.nsToken = "" }
        }
        // Un secreto guardado nunca va a un destino distinto del que tenía.
        let otraFuente = s.source != source
        if !claveNueva && (otraFuente || s.lluEmail.lowercased() != lluEmail.lowercased() || s.lluRegion != lluRegion) { s.lluPassword = "" }
        if !tokenNuevo && (otraFuente || !Settings.mismoDestinoNs(s.nsUrl, nsUrl)) { s.nsToken = "" }
        if tiene("patientName") { s.patientName = Settings.limit(Settings.trim(Json.str(inp, "patientName")), 30) }
        s.urgLow = Settings.clampIn(inp, "urgLow", s.urgLow, 30, 150)
        s.low = Settings.clampIn(inp, "low", s.low, 40, 200)
        s.high = Settings.clampIn(inp, "high", s.high, 100, 400)
        s.urgHigh = Settings.clampIn(inp, "urgHigh", s.urgHigh, 120, 500)
        guard s.urgLow < s.low && s.low < s.high && s.high < s.urgHigh else {
            throw GlucoError("Los rangos deben cumplir: urgente baja < baja < alta < urgente alta")
        }
        if tiene("staleMin") && Json.num(inp, "staleMin") != nil {
            s.staleMin = Settings.clampIn(inp, "staleMin", s.staleMin, 1, 60)
            s.staleMinSet = true
        }
        if !s.staleMinSet { s.staleMin = Settings.staleDefault(s.source) }
        if tiene("nightMode") { let v = Settings.trim(Json.str(inp, "nightMode")); if Settings.NIGHT.contains(v) { s.nightMode = v } }
        if tiene("nightFrom") { s.nightFrom = Settings.hhmm(Json.str(inp, "nightFrom"), s.nightFrom) }
        if tiene("nightTo") { s.nightTo = Settings.hhmm(Json.str(inp, "nightTo"), s.nightTo) }
        s.nightLevel = Settings.clampIn(inp, "nightLevel", s.nightLevel, 10, 90)
        if tiene("demoScenario") { let v = Settings.trim(Json.str(inp, "demoScenario")); if Settings.SCENARIOS.contains(v) { s.demoScenario = v } }
        if tiene("timezone") { s.timezone = Settings.limit(Settings.trim(Json.str(inp, "timezone")), 60) }
        if tiene("burnIn") { s.burnIn = Json.bool(inp, "burnIn") }
        if tiene("openOnBoot") { s.openOnBoot = Json.bool(inp, "openOnBoot") }
        if tiene("appearanceMode") { s.appearanceMode = Settings.oneOf(Json.str(inp, "appearanceMode"), Settings.MODES, s.appearanceMode) }
        if tiene("lightFrom") { s.lightFrom = Settings.hhmm(Json.str(inp, "lightFrom"), s.lightFrom) }
        if tiene("lightTo") { s.lightTo = Settings.hhmm(Json.str(inp, "lightTo"), s.lightTo) }
        if tiene("style") { s.style = Settings.oneOf(Json.str(inp, "style"), Settings.STYLES, s.style) }
        if tiene("palette") { s.palette = Settings.oneOf(Json.str(inp, "palette"), Settings.PALETTES, s.palette) }
        if tiene("customColors") {
            guard let c = Apariencia.normalizarColores(Json.str(inp, "customColors")) else {
                throw GlucoError("Los colores personalizados deben ser 5 códigos #RRGGBB")
            }
            s.customColors = c
        }
        if tiene("highContrast") { s.highContrast = Json.bool(inp, "highContrast") }
        if tiene("numberSize") { s.numberSize = Settings.oneOf(Json.str(inp, "numberSize"), Settings.SIZES, s.numberSize) }
        if tiene("floatSize") { s.floatSize = Settings.oneOf(Json.str(inp, "floatSize"), Settings.FLOAT_SIZES, s.floatSize) }
        if tiene("floatPos") { s.floatPos = Settings.oneOf(Json.str(inp, "floatPos"), Settings.FLOAT_POS, s.floatPos) }
        if Json.bool(inp, "floatPosSet") { s.floatPosSet = true }
        s.floatDx = Settings.clampIn(inp, "floatDx", s.floatDx, Settings.DESPL_AUTO, Settings.DESPL_MAX)
        s.floatDy = Settings.clampIn(inp, "floatDy", s.floatDy, Settings.DESPL_AUTO, Settings.DESPL_MAX)
        s.floatOpacity = Settings.clampIn(inp, "floatOpacity", s.floatOpacity, Settings.OPACIDAD_MIN, Settings.OPACIDAD_MAX)
        if tiene("units") { s.units = Settings.oneOf(Json.str(inp, "units"), Settings.UNITS, s.units) }
        if let al = Json.obj(inp, "alerts") {
            for i in 0..<6 {
                guard let a = Json.obj(al, Settings.ALERTAS[i]) else { continue }
                if a["on"] != nil { s.alertOn[i] = Json.bool(a, "on") }
                if a["sound"] != nil { s.alertSound[i] = Settings.oneOf(Json.str(a, "sound"), Settings.SOUNDS, s.alertSound[i]) }
                s.alertRepeat[i] = Settings.clampIn(a, "repeat", s.alertRepeat[i], 5, 240)
            }
        }
        s.alertNoDataMin = Settings.clampIn(inp, "alertNoDataMin", s.alertNoDataMin, 10, 120)
        s.alertVolume = Settings.clampIn(inp, "alertVolume", s.alertVolume, 0, 100)
        if tiene("alertQuiet") { s.alertQuiet = Json.bool(inp, "alertQuiet") }
        if tiene("alertScreenOff") { s.alertScreenOff = Json.bool(inp, "alertScreenOff") }
        if tiene("alertQuietFrom") { s.alertQuietFrom = Settings.hhmm(Json.str(inp, "alertQuietFrom"), s.alertQuietFrom) }
        if tiene("alertQuietTo") { s.alertQuietTo = Settings.hhmm(Json.str(inp, "alertQuietTo"), s.alertQuietTo) }
        return s
    }

    public static func staleDefault(_ source: String) -> Int { source == "ns" ? 10 : 5 }

    static func mismoDestinoNs(_ a: String, _ b: String) -> Bool {
        let na = Nightscout.normalizeUrl(a), nb = Nightscout.normalizeUrl(b)
        guard let x = na, let y = nb else { return na == nb && trim(a) == trim(b) }
        return Nightscout.destino(x) == Nightscout.destino(y)
    }

    public func missingForSource() -> String? {
        switch source {
        case "llu":
            if lluEmail.isEmpty || !lluEmail.contains("@") { return "Escribe el correo de la cuenta seguidora de LibreLinkUp" }
            if lluPassword.isEmpty { return "Escribe la contraseña de LibreLinkUp" }
        case "ns":
            if nsUrl.isEmpty { return "Escribe la dirección de tu Nightscout" }
        case "demo":
            break
        default:
            return "Elige una fuente de datos"
        }
        return nil
    }

    /// Identifica la cuenta sin secretos (historial local): cambiar la clave no lo borra.
    public func identidad() -> String {
        Hash.sha256Hex(source + "|" + lluEmail.lowercased() + "|" + lluRegion + "|" + nsUrl + "|" + (source == "demo" ? demoScenario : ""))
    }

    /// Identifica cuenta y fuente, para no mezclar cachés al cambiar de configuración.
    public func fingerprint() -> String {
        let base = source + "|" + lluEmail.lowercased() + "|" + lluRegion + "|" + Hash.sha256Hex(lluPassword)
            + "|" + nsUrl + "|" + Hash.sha256Hex(nsToken) + "|" + (source == "demo" ? demoScenario : "")
        return Hash.sha256Hex(base)
    }

    // MARK: - utilidades
    static func intOf(_ v: String?, _ def: Int) -> Int {
        guard let v = v, let n = Int(v.trimmingCharacters(in: .whitespaces)) else { return def }
        return n
    }

    static func clampIn(_ inp: JObj, _ k: String, _ cur: Int, _ lo: Int, _ hi: Int) -> Int {
        guard inp[k] != nil, let d = Json.num(inp, k) else { return cur }
        let v = d.rounded(.toNearestOrAwayFromZero)
        if v < Double(lo) { return lo }
        if v > Double(hi) { return hi }
        return Int(v)
    }

    static func trim(_ s: String?) -> String { (s ?? "").trimmingCharacters(in: .whitespacesAndNewlines) }

    static func oneOf(_ v: String?, _ ok: [String], _ def: String) -> String {
        guard let v = v?.trimmingCharacters(in: .whitespaces), ok.contains(v) else { return def }
        return v
    }

    static func limit(_ s: String, _ n: Int) -> String { s.count > n ? String(s.prefix(n)) : s }

    private static let reHora = try! NSRegularExpression(pattern: "^([01]?\\d|2[0-3]):[0-5]\\d$")

    static func hhmm(_ v: String?, _ def: String) -> String {
        guard let v = v?.trimmingCharacters(in: .whitespaces), Json.coincide(reHora, v) else { return def }
        return v.count == 4 ? "0" + v : v
    }

    static func despl(_ v: Int) -> Int { v < 0 ? DESPL_AUTO : min(DESPL_MAX, v) }
}

/// Une dos almacenes: los secretos se leen del segundo.
final class Combinado: KeyValue {
    let a: KeyValue, b: KeyValue
    init(_ a: KeyValue, _ b: KeyValue) { self.a = a; self.b = b }
    private func de(_ k: String) -> KeyValue { Settings.SECRETOS.contains(k) ? b : a }
    func get(_ k: String) -> String? { de(k).get(k) }
    func put(_ k: String, _ v: String?) { de(k).put(k, v) }
    func remove(_ k: String) { de(k).remove(k) }
}
