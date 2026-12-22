import XCTest
@testable import GlucoCore

/// El puente responde lo mismo que JsBridge.java a la interfaz.
final class PuenteTests: XCTestCase {
    final class Respuestas: @unchecked Sendable {
        private let lock = NSLock()
        private var r: [String: String] = [:]
        func poner(_ id: String, _ j: String) { lock.lock(); r[id] = j; lock.unlock() }
        func de(_ id: String) -> JObj? { lock.lock(); defer { lock.unlock() }; return r[id].flatMap { Json.obj(Json.parse($0)) } }
        func esperar(_ id: String, _ seg: Double = 5) async -> JObj? {
            for _ in 0..<Int(seg * 50) { if let x = de(id) { return x }; try? await Task.sleep(nanoseconds: 20_000_000) }
            return nil
        }
    }

    var alm: Almacenes!
    var resp: Respuestas!
    var avisos = 0

    func puente(_ http: Transporte = FakeHttp()) -> Puente {
        alm = Almacenes(config: MemoriaKV(), secretos: MemoriaKV(), sesion: MemoriaKV(), estado: MemoriaKV(), historial: MemoriaKV(), familia: MemoriaKV())
        resp = Respuestas()
        let r = resp!
        return Puente(almacenes: alm, http: http, resolver: { r.poner($0, $1) },
                      infoEquipo: { ["systemDark": true, "screenW": 390] }, avisarWidgets: { [weak self] in self?.avisos += 1 },
                      reloj: { NOW })
    }

    func testPlataformaSinFuncionesDeAndroid() {
        let p = Json.obj(Json.parse(puente().llamar("getPlatform", [])))!
        XCTAssertEqual(p["platform"] as? String, "ios")
        XCTAssertEqual(p["canExit"] as? Bool, false)
        XCTAssertEqual(p["notifSupported"] as? Bool, false)
        XCTAssertEqual(p["alerts"] as? Bool, false)
        XCTAssertEqual(p["floating"] as? Bool, false)
        XCTAssertEqual(p["systemDark"] as? Bool, true)
        XCTAssertEqual(p["version"] as? String, Puente.VERSION)
    }

    func testGuardarNoDevuelveSecretosYVanAlLlavero() {
        let p = puente()
        let r = Json.obj(Json.parse(p.llamar("saveConfig", ["{\"source\":\"llu\",\"lluEmail\":\"a@b.cl\",\"lluPassword\":\"clave\"}"])))!
        XCTAssertEqual(r["ok"] as? Bool, true)
        XCTAssertFalse(Json.write(r).contains("clave\""), "la contraseña no vuelve")
        XCTAssertEqual(alm.secretos.get("lluPassword"), "clave")
        XCTAssertNil(alm.config.get("lluPassword"))
        let c = Json.obj(Json.parse(p.llamar("getConfig", [])))!
        XCTAssertEqual(c["lluPassword"] as? String, Settings.MASK)
        XCTAssertEqual(c["configured"] as? Bool, true)
        let mal = Json.obj(Json.parse(p.llamar("saveConfig", ["{\"source\":\"llu\",\"lluEmail\":\"\"}"])))!
        XCTAssertEqual(mal["ok"] as? Bool, false)
        let roto = Json.obj(Json.parse(p.llamar("saveConfig", ["no es json"])))!
        XCTAssertEqual(roto["ok"] as? Bool, false)
        XCTAssertGreaterThan(avisos, 0, "los widgets se enteran")
    }

    func testOtraCuentaBorraLaSesion() {
        let p = puente()
        _ = p.llamar("saveConfig", ["{\"source\":\"llu\",\"lluEmail\":\"a@b.cl\",\"lluPassword\":\"clave\"}"])
        alm.sesion.put("llu.token", "t"); alm.sesion.put("llu.patient", "x")
        _ = p.llamar("saveConfig", ["{\"patientName\":\"Trini\"}"])
        XCTAssertEqual(alm.sesion.get("llu.token"), "t", "cambiar el nombre no cierra la sesión")
        _ = p.llamar("saveConfig", ["{\"lluEmail\":\"c@d.cl\",\"lluPassword\":\"otra\"}"])
        XCTAssertNil(alm.sesion.get("llu.token")); XCTAssertNil(alm.sesion.get("llu.patient"))
    }

    func testOlvidarCuentaBorraTodo() throws {
        let p = puente()
        _ = p.llamar("saveConfig", ["{\"source\":\"ns\",\"nsUrl\":\"x.cl\",\"nsToken\":\"tk\",\"style\":\"capas\"}"])
        _ = p.llamar("setHistoryEnabled", [true])
        _ = p.llamar("addFamily", ["Abuela", "abuela.cl", "t2"])
        alm.historial.put("hist.glu", "1,100")
        let r = Json.obj(Json.parse(p.llamar("forgetAccount", [])))!
        XCTAssertEqual(r["ok"] as? Bool, true)
        XCTAssertNil(alm.secretos.get("nsToken")); XCTAssertNil(alm.secretos.get("nsUrl"))
        XCTAssertNil(alm.historial.get("hist.glu"))
        XCTAssertEqual(p.llamar("listFamily", []), "[]")
        XCTAssertEqual(p.ajustes().style, "capas", "la apariencia se conserva")
        XCTAssertEqual(Json.obj(Json.parse(p.llamar("getConfig", [])))?["configured"] as? Bool, false)
    }

    func testPreferenciasDeLaInterfaz() {
        let p = puente()
        p.llamar("uiSet", ["avisoAceptado", "2.5.1"])
        XCTAssertEqual(p.llamar("uiGet", ["avisoAceptado"]), "2.5.1")
        p.llamar("uiSet", ["../malo", "x"])
        XCTAssertNil(p.llamar("uiGet", ["../malo"]))
        p.llamar("uiSet", ["grande", String(repeating: "x", count: 3000)])
        XCTAssertNil(p.llamar("uiGet", ["grande"]))
        p.llamar("uiSet", ["avisoAceptado", NSNull()])
        XCTAssertNil(p.llamar("uiGet", ["avisoAceptado"]))
    }

    func testHistorialYFamilia() {
        let p = puente()
        XCTAssertEqual(p.llamar("getHistoryState", []), "{\"activo\":false}")
        p.llamar("setHistoryEnabled", [true])
        XCTAssertEqual(p.llamar("getHistoryState", []), "{\"activo\":true}")
        XCTAssertEqual(p.llamar("getHistory", [12]), "{\"glu\":[],\"res\":[]}")
        XCTAssertEqual(Json.obj(Json.parse(p.llamar("addFamily", ["", "x.cl", ""])))?["ok"] as? Bool, false)
        XCTAssertEqual(Json.obj(Json.parse(p.llamar("addFamily", ["Abuela", "abuela.cl", "secreto"])))?["ok"] as? Bool, true)
        let l = p.llamar("listFamily", [])!
        XCTAssertTrue(l.contains("\"hasToken\":true") && !l.contains("secreto"), "el token no vuelve")
        p.llamar("removeFamily", [0])
        XCTAssertEqual(p.llamar("listFamily", []), "[]")
    }

    func testLecturaAsincrona() async {
        let h = FakeHttp().on("sgv.json", 200, fx("ns_entries.json"))
        h.espera = 100_000_000
        let p = puente(h)
        _ = p.llamar("saveConfig", ["{\"source\":\"ns\",\"nsUrl\":\"mi.ns.cl\"}"])
        p.llamar("setHistoryEnabled", [true])
        XCTAssertNil(p.llamar("requestReading", [false, "p1"]))
        XCTAssertNil(p.llamar("requestReading", [false, "p2"]))
        XCTAssertNil(p.llamar("requestReading", [false, "../x"]), "id inválido: se ignora")
        let r1 = await resp.esperar("p1"), r2 = await resp.esperar("p2")
        XCTAssertEqual(r1?["mgdl"] as? Int, 187)
        XCTAssertEqual(r2?["mgdl"] as? Int, 187, "la segunda espera a la consulta en curso")
        XCTAssertEqual(h.llamadas.filter { $0.url.contains("sgv.json") }.count, 1)
        XCTAssertEqual(r1?["source"] as? String, "ns")
        XCTAssertFalse((Json.obj(Json.parse(p.llamar("getHistory", [24])))?["glu"] as? [Any] ?? []).isEmpty, "con el historial encendido guarda")
    }

    func testProbarYFamilia() async {
        let h = FakeHttp().on("otro.cl", 200, fx("ns_entries.json")).on("mi.ns.cl", 200, fx("ns_entries.json")).on("abuela.cl", 401, "{}")
        let p = puente(h)
        p.llamar("testConfig", ["{\"source\":\"ns\",\"nsUrl\":\"otro.cl\"}", "p7"])
        let t = await resp.esperar("p7")
        XCTAssertEqual(t?["ok"] as? Bool, true)
        XCTAssertNil(alm.config.get("source"), "probar no guarda")
        _ = p.llamar("saveConfig", ["{\"source\":\"ns\",\"nsUrl\":\"mi.ns.cl\"}"])
        _ = p.llamar("addFamily", ["Abuela", "abuela.cl", ""])
        p.llamar("getFamily", ["p8"])
        let f = await resp.esperar("p8")
        let personas = f?["personas"] as? [JObj] ?? []
        XCTAssertEqual(personas.count, 2)
        XCTAssertEqual(personas.first?["principal"] as? Bool, true)
        XCTAssertLessThanOrEqual((personas.first?["history"] as? [Any])?.count ?? 99, 36)
        XCTAssertEqual(personas.last?["patient"] as? String, "Abuela")
        XCTAssertEqual(personas.last?["ok"] as? Bool, false)
        p.llamar("chooseFamily", ["x", "p9"])
        let e = await resp.esperar("p9")
        XCTAssertEqual(e?["ok"] as? Bool, false, "elegir solo con LibreLinkUp")
        p.llamar("checkUpdate", [true, "p10"])
        let u = await resp.esperar("p10")
        XCTAssertEqual(u?["estado"] as? String, "omitida", "en iPhone actualiza la App Store")
    }

    func testRecorteDeHistoria() {
        var m: JObj = ["history": (0..<200).reversed().map { ["t": NOW - Int64($0) * 60, "v": 100] as JObj }]
        Puente.recortarHistoria(&m, NOW)
        let h = m["history"] as! [JObj]
        XCTAssertLessThanOrEqual(h.count, 36)
        XCTAssertEqual(h.last?["t"] as? Int64, NOW, "siempre queda el último")
    }
}
