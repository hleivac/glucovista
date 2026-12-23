import XCTest
@testable import GlucoCore

final class NightscoutTests: XCTestCase {
    func ns(_ url: String = "mi.ns.cl", _ token: String = "") -> Settings {
        let s = Settings(); s.source = "ns"; s.nsUrl = url; s.nsToken = token; return s
    }

    func testDirecciones() throws {
        XCTAssertEqual(Nightscout.normalizeUrl("mi.ns.cl/"), "https://mi.ns.cl")
        XCTAssertEqual(Nightscout.normalizeUrl(" http://192.168.1.5:1337// "), "http://192.168.1.5:1337")
        XCTAssertEqual(Nightscout.normalizeUrl("https://x.cl/ns/"), "https://x.cl/ns")
        XCTAssertNil(Nightscout.normalizeUrl("javascript:alert(1)"))
        XCTAssertNil(Nightscout.normalizeUrl("https://x.cl/a?b=1"))
        let u = try Nightscout.buildUrl("mi.ns.cl", "lector-1 a&b=", "/api/v1/entries/sgv.json", 5)
        XCTAssertEqual(u, "https://mi.ns.cl/api/v1/entries/sgv.json?count=5&token=lector-1%20a%26b%3D")
        XCTAssertThrowsError(try Nightscout.buildUrl("http://mi.ns.cl", "tok")) { e in
            XCTAssertEqual((e as? GlucoError)?.mensaje, Nightscout.MSG_HTTP_TOKEN)
        }
        XCTAssertNoThrow(try Nightscout.buildUrl("http://192.168.1.5", "tok"))
        XCTAssertNoThrow(try Nightscout.buildUrl("http://casa.local", "tok"))
        XCTAssertTrue(RedSegura.esLocal("10.0.0.2")); XCTAssertTrue(RedSegura.esLocal("172.20.1.1")); XCTAssertFalse(RedSegura.esLocal("172.32.0.1"))
        XCTAssertFalse(RedSegura.esLocal("999.1.1.1")); XCTAssertTrue(RedSegura.esLocal("fd00::1")); XCTAssertFalse(RedSegura.esLocal("8.8.8.8"))
        XCTAssertEqual(RedSegura.host("https://[fd00::1]:8080/x"), "fd00::1")
    }

    func testLectura() async {
        let h = FakeHttp().on("https://mi.ns.cl/api/v1/entries/sgv.json?count=", 200, fx("ns_entries.json"))
        let r = await cliente(h).read(ns("mi.ns.cl", "t0k"), force: false)
        XCTAssertTrue(r.ok)
        XCTAssertEqual(r.mgdl, 187)
        XCTAssertEqual(r.trend, 3)
        XCTAssertEqual(r.time, 1795129440)
        XCTAssertEqual(r.history.count, 3)
        XCTAssertTrue(h.llamadas[0].url.hasSuffix("&token=t0k"))
        let r2 = await cliente(FakeHttp().on("sgv.json", 401, "{\"status\":401}")).read(ns(), force: false)
        XCTAssertTrue(r2.error?.contains("token") == true)
        let r3 = await cliente(FakeHttp().on("sgv.json", 200, fx("ns_nodate.json"))).read(ns(), force: false)
        XCTAssertEqual(r3.mgdl, 95); XCTAssertNil(r3.time); XCTAssertFalse(r3.isFresh(NOW, 5))
        let r4 = await cliente(FakeHttp().on("sgv.json", 200, "<html>")).read(ns(), force: false)
        XCTAssertFalse(r4.ok)
    }

    func testBomba() async {
        let t = NOW
        let loop = "[{\"created_at\":\"\(iso(t - 120))\",\"loop\":{\"iob\":{\"iob\":1.35},\"cob\":{\"cob\":22}}},{\"created_at\":\"\(iso(t - 200))\",\"pump\":{\"reservoir\":84.5,\"battery\":{\"percent\":40}}}]"
        var r = Reading()
        Nightscout.parseDeviceStatus(loop, &r, t)
        XCTAssertEqual(r.iob!, 1.35, accuracy: 1e-9); XCTAssertEqual(r.cob, 22); XCTAssertEqual(r.reservoir, 84.5)
        XCTAssertEqual(r.pumpBattery, 40); XCTAssertEqual(r.pumpAt, t - 120)
        var a = Reading()
        Nightscout.parseDeviceStatus("[{\"created_at\":\"\(iso(t - 60))\",\"openaps\":{\"iob\":[{\"iob\":-0.4}],\"suggested\":{\"COB\":5}}}]", &a, t)
        XCTAssertEqual(a.iob, -0.4); XCTAssertEqual(a.cob, 5)
        var m = Reading()
        Nightscout.parseDeviceStatus("[{\"created_at\":\"\(iso(t - 300))\",\"pump\":{\"iob\":{\"bolusiob\":2.1},\"reservoir\":120,\"battery\":{\"percent\":75}}}]", &m, t)
        XCTAssertTrue(m.iob == 2.1 && m.reservoir == 120 && m.pumpBattery == 75 && m.cob == nil)
        var v = Reading()
        Nightscout.parseDeviceStatus("[{\"created_at\":\"\(iso(t - 3600))\",\"loop\":{\"iob\":{\"iob\":3}}}]", &v, t)
        XCTAssertNil(v.iob)
        var x = Reading()
        Nightscout.parseDeviceStatus("[{\"created_at\":\"\(iso(t))\",\"loop\":{\"iob\":{\"iob\":\"NaN\"},\"cob\":{\"cob\":-4}},\"pump\":{\"battery\":{\"percent\":250},\"reservoir\":\"50+\"}}]", &x, t)
        XCTAssertTrue(x.iob == nil && x.cob == nil && x.pumpBattery == nil && x.reservoir == nil)
        XCTAssertEqual(LluTime.isoUtc("2026-11-19T23:07:00Z"), 1795129620)
        XCTAssertEqual(LluTime.isoUtc("2026-11-19T20:07:00.123-03:00"), 1795129620)
        XCTAssertNil(LluTime.isoUtc("2026-13-40T99:00:00Z"))

        let s = ns("mi.ns.cl", "t0k")
        let ok = await cliente(FakeHttp().on("sgv.json", 200, fx("ns_entries.json")).on("devicestatus.json?count=6&token=t0k", 200, loop)).read(s, force: false)
        XCTAssertTrue(ok.ok && ok.iob != nil && ok.reservoir != nil)
        let sin = await cliente(FakeHttp().on("sgv.json", 200, fx("ns_entries.json")).on("devicestatus", 0, "!io")).read(s, force: false)
        XCTAssertTrue(sin.ok && sin.mgdl != nil && sin.iob == nil)
    }
}

final class ClienteTests: XCTestCase {
    func ns() -> Settings { let s = Settings(); s.source = "ns"; s.nsUrl = "mi.ns.cl"; return s }

    func testReglasDeDatoViejo() {
        var r = Reading(); r.mgdl = 120; r.ok = true
        r.time = NOW - 240; XCTAssertTrue(r.isFresh(NOW, 5))
        r.time = NOW - 300; XCTAssertTrue(r.isFresh(NOW, 5))
        r.time = NOW - 301; XCTAssertFalse(r.isFresh(NOW, 5)); XCTAssertEqual(r.ageMinutes(NOW), 5)
        r.time = NOW + 1200; XCTAssertFalse(r.isFresh(NOW, 5))
        r.time = NOW + 30; XCTAssertTrue(r.isFresh(NOW, 5)); XCTAssertEqual(r.ageMinutes(NOW), 0)
        XCTAssertEqual(WidgetTexto.textoEdad(0), "ahora"); XCTAssertEqual(WidgetTexto.textoEdad(3), "hace 3 min"); XCTAssertEqual(WidgetTexto.textoEdad(125), "hace 2 h 5 min")
        r.mgdl = 800
        XCTAssertEqual(r.toMap(NOW, 5)["ok"] as? Bool, false, "un valor fuera de rango nunca llega a la interfaz")
        XCTAssertTrue(r.toMap(NOW, 5)["mgdl"] is NSNull)
    }

    func testCache() async {
        let h = FakeHttp().on("sgv.json", 200, fx("ns_entries.json")).on("sgv.json", 200, fx("ns_entries.json")).on("sgv.json", 200, fx("ns_entries.json"))
        let clk = Reloj()
        let dc = cliente(h, MemoriaKV(), clk)
        _ = await dc.read(ns(), force: false)
        clk.t += 10
        var r = await dc.read(ns(), force: false); XCTAssertTrue(r.cached)
        r = await dc.read(ns(), force: true); XCTAssertTrue(r.cached, "forzar antes de 15 s no consulta")
        clk.t += 40
        r = await dc.read(ns(), force: false); XCTAssertFalse(r.cached)
        clk.t += 20
        r = await dc.read(ns(), force: true); XCTAssertFalse(r.cached)
        let reales = await dc.realFetches
        XCTAssertEqual(reales, 3)
    }

    func testPedidosSimultaneos() async {
        let h = FakeHttp().on("sgv.json", 200, fx("ns_entries.json")).on("sgv.json", 200, fx("ns_entries.json"))
        h.espera = 50_000_000
        let dc = cliente(h)
        let s = ns()
        await withTaskGroup(of: Void.self) { g in for _ in 0..<4 { g.addTask { _ = await dc.read(s, force: false) } } }
        XCTAssertEqual(h.llamadas.filter { $0.url.contains("sgv.json") }.count, 1, "4 pedidos simultáneos = 1 consulta real")
    }

    func testCambioDePersonaDescartaLaConsultaEnCurso() async {
        let h = FakeHttp().on("sgv.json", 200, fx("ns_entries.json")).on("sgv.json", 200, fx("ns_entries.json"))
        h.espera = 150_000_000
        let dc = cliente(h)
        let avisos = Reloj(); avisos.t = 0
        dc.escucha = { _, _ in avisos.t += 1 }
        let s = ns()
        async let r = dc.read(s, force: false)
        try? await Task.sleep(nanoseconds: 40_000_000)
        dc.olvidar()                         // se eligió otra persona mientras se consultaba
        let lectura = await r
        XCTAssertTrue(lectura.ok)
        XCTAssertEqual(h.llamadas.filter { $0.url.contains("sgv.json") }.count, 2, "la consulta anterior se descarta y se repite")
        XCTAssertEqual(avisos.t, 1, "solo se avisa (y guarda para el widget) la lectura nueva")
    }

    func testFallaConservaLaUltima() async {
        let clk = Reloj()
        let dc = cliente(FakeHttp().on("sgv.json", 200, fx("ns_entries.json")).on("sgv.json", 0, "!io"), MemoriaKV(), clk)
        _ = await dc.read(ns(), force: false)
        clk.t += 60
        let r = await dc.read(ns(), force: false)
        XCTAssertFalse(r.ok); XCTAssertEqual(r.mgdl, 187); XCTAssertEqual(r.time, 1795129440)
        XCTAssertEqual(r.error, "Error de red. Se reintentará.")
    }

    func testDemo() async {
        let s = Settings(); s.source = "demo"
        let r = await cliente(FakeHttp()).read(s, force: false)
        XCTAssertTrue(r.ok); XCTAssertEqual(r.patient, "Paciente de prueba"); XCTAssertGreaterThan(r.history.count, 100)
        s.demoScenario = "sindatos"
        let v = await cliente(FakeHttp()).read(s, force: false)
        XCTAssertFalse(v.isFresh(NOW, 5))
    }
}

final class AjustesTests: XCTestCase {
    func testSecretosEnmascarados() throws {
        let s = llu(); s.nsToken = "tok"
        let pub = s.toPublicMap()
        XCTAssertEqual(pub["lluPassword"] as? String, Settings.MASK)
        XCTAssertEqual(pub["nsToken"] as? String, Settings.MASK)
        XCTAssertFalse(Json.write(pub).contains("secreta"))
        var m = try s.merged(Json.obj(Json.parse("{\"lluPassword\":\"\",\"patientName\":\"Abuela\"}")))
        XCTAssertEqual(m.lluPassword, "secreta"); XCTAssertEqual(m.patientName, "Abuela")
        m = try s.merged(Json.obj(Json.parse("{\"lluPassword\":\"\(Settings.MASK)\",\"nsToken\":\"\(Settings.MASK)\"}")))
        XCTAssertEqual(m.lluPassword, "secreta"); XCTAssertEqual(m.nsToken, "tok")
        m = try s.merged(Json.obj(Json.parse("{\"lluPassword\":\"nueva\"}")))
        XCTAssertEqual(m.lluPassword, "nueva")
        XCTAssertThrowsError(try s.merged(Json.obj(Json.parse("{\"low\":190,\"high\":180}"))))
        m = try s.merged(Json.obj(Json.parse("{\"staleMin\":500,\"lluRegion\":\"global\"}")))
        XCTAssertEqual(m.staleMin, 60); XCTAssertEqual(m.lluRegion, "auto")
        m = try s.merged(Json.obj(Json.parse("{\"staleMin\":1e300,\"urgLow\":-1e300}")))
        XCTAssertEqual(m.staleMin, 60); XCTAssertEqual(m.urgLow, 30)
    }

    func testSecretoNoViajaAOtroDestino() throws {
        let s = llu()
        XCTAssertEqual(try s.merged(["lluEmail": "otro@x.cl"]).lluPassword, "", "otro correo: la contraseña no se reusa")
        XCTAssertEqual(try s.merged(["lluRegion": "eu"]).lluPassword, "", "otra región: tampoco")
        let n = Settings(); n.source = "ns"; n.nsUrl = "https://a.cl"; n.nsToken = "tok"
        XCTAssertEqual(try n.merged(["nsUrl": "https://b.cl"]).nsToken, "", "otro Nightscout: el token no se envía")
        XCTAssertEqual(try n.merged(["nsUrl": "https://A.cl/"]).nsToken, "tok", "misma dirección escrita distinto: se conserva")
    }

    func testGuardarYCargarConLlavero() {
        let normal = MemoriaKV(), llavero = MemoriaKV()
        let s = llu(); s.nsUrl = "https://x.cl"; s.nsToken = "tk"; s.style = "aurora"
        s.save(normal, secretos: llavero)
        XCTAssertNil(normal.get("lluPassword")); XCTAssertNil(normal.get("nsToken")); XCTAssertNil(normal.get("lluEmail"))
        XCTAssertEqual(llavero.get("lluPassword"), "secreta")
        let c = Settings.load(normal, secretos: llavero)
        XCTAssertEqual(c.lluPassword, "secreta"); XCTAssertEqual(c.style, "aurora"); XCTAssertEqual(c.nsToken, "tk")
        XCTAssertEqual(Settings().style, "brisa"); XCTAssertEqual(Settings().appearanceMode, "oscuro")
    }

    func testDatoViejoSegunFuente() throws {
        let n = try Settings().merged(["source": "ns", "nsUrl": "x.cl"])
        XCTAssertEqual(n.staleMin, 10)
        let e = try Settings().merged(["source": "ns", "nsUrl": "x.cl", "staleMin": 5])
        XCTAssertEqual(e.staleMin, 5); XCTAssertTrue(e.staleMinSet)
        let kv = MemoriaKV(); kv.put("staleMin", "5"); kv.put("source", "ns")
        XCTAssertEqual(Settings.load(kv).staleMin, 5, "lo guardado se respeta")
    }

    func testAlertaSinDatosPorDefecto() {
        XCTAssertTrue(Settings.load(MemoriaKV()).alertOn[4], "instalación nueva: sin datos encendida")
        let previa = MemoriaKV(); previa.put("source", "llu")
        let p = Settings.load(previa)
        XCTAssertTrue(p.alertOn[0]); XCTAssertFalse(p.alertOn[4], "instalación previa sin la clave: no se enciende")
        let apag = MemoriaKV(); apag.put("alert.sindatos.on", "0")
        XCTAssertFalse(Settings.load(apag).alertOn[4], "apagada a mano: se respeta")
    }

    func testHash() {
        XCTAssertEqual(Hash.sha256Hex(""), "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855")
        XCTAssertEqual(Hash.sha256Hex("abc"), "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
        XCTAssertEqual(Hash.sha256Hex(String(repeating: "a", count: 1000)), "41edece42d63e8d9bf515a9ba6932e1c20cbc9f5a5d134645adb5db1b9737ea3")
        XCTAssertEqual(Hash.hmacSha256Hex("key", "The quick brown fox jumps over the lazy dog"), "f7bc83f430538424b13298e6aa6fb143ef4d59a14946175997479dbc2d1a3cd8")
        XCTAssertEqual(Hash.randomHex(16).count, 32)
        XCTAssertNotEqual(Hash.randomHex(16), Hash.randomHex(16))
    }
}

final class HistorialFamiliaTests: XCTestCase {
    func glu(_ h: Historial) -> [[Any]] { h.mapa(0, 0)["glu"] as! [[Any]] }

    func testHistorial() {
        let kv = MemoriaKV()
        let h = Historial(kv)
        var r0 = Reading(); r0.ok = true; r0.time = NOW; r0.mgdl = 100
        XCTAssertFalse(h.activo())
        h.agregar("a", r0, NOW)
        XCTAssertNil(kv.get("hist.glu")); XCTAssertTrue(glu(h).isEmpty)
        kv.put("hist.glu", "\(NOW),120"); kv.put("hist.id", "a")
        XCTAssertTrue(glu(h).isEmpty); XCTAssertNil(kv.get("hist.glu"), "lo guardado sin permiso se borra")
        h.activar(true)
        var r = Reading(); r.ok = true; r.time = NOW; r.mgdl = 120
        for i in 1...150 { r.history.append(Punto(NOW - Int64(i) * 300, Int64(100 + i % 50))) }
        h.agregar("a", r, NOW)
        XCTAssertEqual(glu(h).count, 151)
        var r2 = Reading(); r2.ok = true; r2.time = NOW + 60; r2.mgdl = 121
        h.agregar("a", r, NOW); h.agregar("a", r2, NOW + 60)
        XCTAssertEqual(glu(h).count, 151, "un punto cada 4 min")
        var r3 = Reading(); r3.ok = true; r3.time = NOW + 300; r3.mgdl = 125
        h.agregar("a", r3, NOW + 300)
        XCTAssertEqual(glu(h).count, 152)
        var r4 = Reading(); r4.ok = true; r4.time = NOW + 60 * 3600; r4.mgdl = 130
        h.agregar("a", r4, NOW + 60 * 3600)
        XCTAssertEqual(glu(h).count, 1, "se recorta a 50 h")
        var r6 = Reading(); r6.ok = true; r6.time = NOW + 62 * 3600; r6.mgdl = 140
        h.agregar("b", r6, NOW + 62 * 3600)
        XCTAssertEqual(glu(h).count, 1)
        XCTAssertEqual((glu(h)[0][1] as? Int64), 140, "otra cuenta empieza de cero")
        h.activar(false)
        XCTAssertFalse(h.activo()); XCTAssertTrue(glu(h).isEmpty)

        let hr = Historial(MemoriaKV()); hr.activar(true)
        let u: [Double] = [100, 99.5, 99, 90, 200], dt: [Int64] = [0, 600, 1800, 3600, 3700]
        for i in 0..<5 {
            var x = Reading(); x.ok = true; x.time = NOW + dt[i]; x.mgdl = 110; x.reservoir = u[i]; x.pumpAt = NOW + dt[i]
            hr.agregar("p", x, NOW + dt[i])
        }
        let res = hr.mapa(0, 0)["res"] as! [[Any]]
        XCTAssertEqual(res.count, 4)
        XCTAssertEqual(res[3][1] as? Double, 200)
        XCTAssertEqual((hr.mapa(NOW, NOW + 999999)["res"] as! [[Any]]).count, 0)
    }

    func testFamilia() throws {
        let kv = MemoriaKV()
        let f = Familia(kv)
        try f.agregar("Abuela", "abuela.ns.cl", "tk1")
        XCTAssertEqual(f.lista().count, 1)
        XCTAssertEqual(f.lista()[0].url, "https://abuela.ns.cl")
        XCTAssertThrowsError(try f.agregar("Otra", "https://ABUELA.ns.cl/", ""), "repetido")
        XCTAssertThrowsError(try f.agregar("", "x.cl", ""))
        XCTAssertThrowsError(try f.agregar("X", "javascript:alert(1)", ""))
        XCTAssertThrowsError(try f.agregar("X", "http://lejos.cl", "tk"), "token por http público")
        try f.agregar("B", "b.cl", ""); try f.agregar("C", "c.cl", ""); try f.agregar("D", "d.cl", "")
        XCTAssertThrowsError(try f.agregar("E", "e.cl", ""), "máximo 4")
        f.quitar(0)
        XCTAssertEqual(f.lista().map { $0.nombre }, ["B", "C", "D"])
        XCTAssertNil(kv.get("f3.url"))
        f.borrarTodo()
        XCTAssertTrue(f.lista().isEmpty)
    }

    func testTextosDelWidget() {
        var r = Reading(); r.ok = true; r.mgdl = 112; r.time = NOW; r.trend = 0
        r.history = [Punto(NOW - 600, 120), Punto(NOW - 300, 116), Punto(NOW, 112)]
        XCTAssertEqual(WidgetTexto.delta5(r), -4)
        XCTAssertEqual(WidgetTexto.textoDelta(-4, "mgdl"), "−4")
        XCTAssertEqual(WidgetTexto.textoDelta(4, "mmol"), "+0,2")
        XCTAssertEqual(WidgetTexto.textoDelta(0.3, "mgdl"), "±0")
        XCTAssertEqual(WidgetTexto.textoDelta(nil, "mgdl"), "")
        let s = Settings()
        let st = Rangos.estado(r, s, NOW)
        XCTAssertEqual(WidgetTexto.pie(r, st, NOW, "mgdl", false), "−4 · en rango")
        XCTAssertEqual(WidgetTexto.pie(r, st, NOW, "mgdl", true), "mg/dL · −4")
        XCTAssertEqual(WidgetTexto.pie(r, Rangos.STALE, NOW + 24 * 60, "mgdl", false), "hace 24 min")
        XCTAssertEqual(WidgetTexto.pie(r, Rangos.URG_LOW, NOW, "mgdl", false), "−4 · ahora")
        XCTAssertTrue(WidgetTexto.cabecera(r, st, NOW + 60, "Trini", "18:57", false) == ("Trini", "1 min"))
        XCTAssertEqual(WidgetTexto.cabecera(r, st, NOW, "Trini", "18:57", true).0, "Trini · 18:57")
        XCTAssertEqual(WidgetTexto.cabecera(r, Rangos.URG_LOW, NOW, "Trini", "", false).0, "URGENTE BAJA")
        XCTAssertEqual(WidgetTexto.cabecera(r, Rangos.STALE, NOW, "Trini", "", false).0, "Sin datos")
        XCTAssertEqual(WidgetTexto.primerNombre(" Trinidad Rojas "), "Trinidad")
        XCTAssertEqual(WidgetTexto.textoValor(112, "mmol"), "6,2")
        XCTAssertEqual(Rangos.clasificar(55, s), Rangos.URG_LOW); XCTAssertEqual(Rangos.clasificar(70, s), Rangos.IN_RANGE)
        XCTAssertEqual(Rangos.clasificar(181, s), Rangos.HIGH); XCTAssertEqual(Rangos.clasificar(250, s), Rangos.URG_HIGH)
    }
}
