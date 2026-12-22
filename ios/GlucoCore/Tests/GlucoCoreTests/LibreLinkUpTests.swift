import XCTest
@testable import GlucoCore

final class LibreLinkUpTests: XCTestCase {
    func testRedireccionYLectura() async {
        let h = FakeHttp()
            .on("https://api.libreview.io/llu/auth/login", 200, fx("llu_login_redirect.json"))
            .on("https://api-eu.libreview.io/llu/auth/login", 200, fx("llu_login_ok.json"))
            .on("https://api-eu.libreview.io/llu/connections", 200, fx("llu_connections.json"))
            .on("https://api-eu.libreview.io/llu/connections/bbbb2222-0000-4000-8000-000000000002/graph", 200, fx("llu_graph.json"))
        let kv = MemoriaKV()
        let r = await cliente(h, kv).read(llu(), force: false)
        XCTAssertTrue(r.ok, r.error ?? "")
        XCTAssertEqual(r.mgdl, 142)
        XCTAssertEqual(r.trend, 1)
        XCTAssertEqual(r.time, 1795129500)
        XCTAssertEqual(r.ageMinutes(NOW), 2)
        XCTAssertEqual(r.patient, "Ana Rojas")
        XCTAssertEqual(r.history.count, 4, "descarta la fecha ilegible")
        XCTAssertEqual(r.history[2].v, 110, "Value en mmol/L")
        XCTAssertLessThan(r.history[0].t, r.history[1].t)
        let login = h.llamadas[0]
        XCTAssertEqual(login.metodo, "POST")
        XCTAssertEqual(login.cabeceras["product"], "llu.android")
        XCTAssertEqual(login.cabeceras["version"], "4.16.0")
        XCTAssertEqual(login.cabeceras["Accept"], "application/json")
        XCTAssertEqual(login.cabeceras["Cache-Control"], "no-cache")
        XCTAssertTrue(login.cuerpo!.contains("\"email\":\"seguidor@ejemplo.cl\"") && login.cuerpo!.contains("\"password\":\"secreta\""))
        let conn = h.llamadas[2]
        XCTAssertEqual(conn.cabeceras["Authorization"], "Bearer eyJhbGciOiJIUzI1NiJ9.ejemplo.firma")
        XCTAssertEqual(conn.cabeceras["Account-Id"], Hash.sha256Hex("7f3c1a52-90de-4b7a-a1c4-5e2b8d6f0a11"))
        XCTAssertEqual(kv.get("llu.server"), "https://api-eu.libreview.io")
    }

    func testVersionMinima() async {
        let h = FakeHttp()
            .on("/llu/auth/login", 200, fx("llu_login_minver.json"))
            .on("/llu/auth/login", 200, fx("llu_login_ok.json"))
            .on("/llu/connections", 200, fx("llu_connections.json"))
            .on("/graph", 200, fx("llu_graph.json"))
        let kv = MemoriaKV()
        let r = await cliente(h, kv).read(llu(), force: false)
        XCTAssertTrue(r.ok, r.error ?? "")
        XCTAssertEqual(h.llamadas[0].cabeceras["version"], "4.16.0")
        XCTAssertEqual(h.llamadas[1].cabeceras["version"], "4.17.0")
        XCTAssertEqual(h.llamadas[3].cabeceras["version"], "4.17.0")
        XCTAssertEqual(kv.get("llu.version"), "4.17.0")
    }

    func testErroresDeIngreso() async {
        var r = await cliente(FakeHttp().on("/llu/auth/login", 200, fx("llu_login_status4.json"))).read(llu(), force: false)
        XCTAssertFalse(r.ok); XCTAssertEqual(r.error, LibreLinkUp.MSG_TERMS); XCTAssertNil(r.mgdl)
        r = await cliente(FakeHttp().on("/llu/auth/login", 200, fx("llu_login_bad.json"))).read(llu(), force: false)
        XCTAssertEqual(r.error, LibreLinkUp.MSG_LOGIN)
        r = await cliente(FakeHttp().on("/llu/auth/login", 502, "<html>Bad gateway</html>")).read(llu(), force: false)
        XCTAssertTrue(r.error?.contains("502") == true, r.error ?? "")
        r = await cliente(FakeHttp().on("/llu/auth/login", 200, fx("llu_login_ok.json")).on("/llu/connections", 200, fx("llu_connections_empty.json"))).read(llu(), force: false)
        XCTAssertEqual(r.error, LibreLinkUp.MSG_NO_PATIENT)
        let bucle = FakeHttp()
        for _ in 0..<5 { bucle.on("/llu/auth/login", 200, fx("llu_login_redirect.json")) }
        r = await cliente(bucle).read(llu(), force: false)
        XCTAssertEqual(r.error, LibreLinkUp.MSG_LOOP)
        XCTAssertLessThanOrEqual(bucle.llamadas.count, 5)
    }

    func testSesionReutilizadaYReingreso() async {
        let h = FakeHttp()
            .on("/llu/auth/login", 200, fx("llu_login_ok.json"))
            .on("/llu/connections", 200, fx("llu_connections.json"))
            .on("/graph", 200, fx("llu_graph.json"))
            .on("/graph", 200, fx("llu_graph.json"))
        let kv = MemoriaKV(), clk = Reloj()
        let dc = cliente(h, kv, clk)
        _ = await dc.read(llu(), force: false)
        clk.t += 60
        let r = await dc.read(llu(), force: false)
        XCTAssertTrue(r.ok && !r.cached)
        XCTAssertEqual(h.llamadas.count, 4, "sin nuevo login ni connections")
        clk.t += 60
        let r2 = await cliente(FakeHttp().on("/graph", 200, fx("llu_graph.json")), kv, clk).read(llu(), force: false)
        XCTAssertTrue(r2.ok, "sesión guardada reutilizada")
        let otra = llu(); otra.lluPassword = "otra"
        let r3 = await cliente(FakeHttp().on("/llu/auth/login", 200, fx("llu_login_bad.json")), kv, clk).read(otra, force: false)
        XCTAssertEqual(r3.error, LibreLinkUp.MSG_LOGIN, "credenciales nuevas obligan a ingresar")

        let kv2 = MemoriaKV(), c2 = Reloj()
        let h2 = FakeHttp()
            .on("/llu/auth/login", 200, fx("llu_login_ok.json")).on("/llu/connections", 200, fx("llu_connections.json"))
            .on("/graph", 200, fx("llu_graph.json")).on("/graph", 401, "{\"message\":\"unauthorized\"}")
            .on("/llu/auth/login", 200, fx("llu_login_ok.json")).on("/llu/connections", 200, fx("llu_connections.json"))
            .on("/graph", 200, fx("llu_graph.json"))
        let dc2 = cliente(h2, kv2, c2)
        _ = await dc2.read(llu(), force: false)
        c2.t += 60
        let r4 = await dc2.read(llu(), force: false)
        XCTAssertTrue(r4.ok, r4.error ?? "")
        XCTAssertEqual(h2.llamadas.count, 7, "un solo reingreso")

        c2.t = 1795734420 - 100   // token por vencer (dentro del margen)
        let h3 = FakeHttp().on("/llu/auth/login", 200, fx("llu_login_ok.json")).on("/llu/connections", 200, fx("llu_connections.json")).on("/graph", 200, fx("llu_graph.json"))
        _ = await cliente(h3, kv2, c2).read(llu(), force: false)
        XCTAssertEqual(h3.llamadas[0].metodo, "POST")
    }

    func testHoraIlegible() async {
        let h = FakeHttp().on("/llu/auth/login", 200, fx("llu_login_ok.json")).on("/llu/connections", 200, fx("llu_connections.json")).on("/graph", 200, fx("llu_graph_badtime.json"))
        let r = await cliente(h).read(llu(), force: false)
        XCTAssertTrue(r.ok)
        XCTAssertNil(r.time)
        XCTAssertFalse(r.isFresh(NOW, 5))
        XCTAssertNil(r.trend)
        let m = r.toMap(NOW, 5)
        XCTAssertEqual(m["stale"] as? Bool, true)
        XCTAssertTrue(m["ageMin"] is NSNull)
    }

    func testFamiliaYElegir() async throws {
        let kv = MemoriaKV(), clk = Reloj()
        let dc = cliente(FakeHttp().on("/llu/auth/login", 200, fx("llu_login_ok.json")).on("/llu/connections", 200, fx("llu_connections.json")), kv, clk)
        let fam = try await dc.familiaLlu(llu())
        XCTAssertEqual(fam.count, 2)
        XCTAssertTrue(!fam[0].r.ok && fam[0].r.patient == "Sin Sensor")
        XCTAssertTrue(fam[1].r.ok && fam[1].r.mgdl == 139 && fam[1].r.patient == "Ana Rojas")
        XCTAssertEqual(fam[0].id, "aaaa1111-0000-4000-8000-000000000001")
        let antes = dc.identidadHistorial(llu())
        try dc.elegirLlu("aaaa1111-0000-4000-8000-000000000001")
        XCTAssertNotEqual(antes, dc.identidadHistorial(llu()))
        XCTAssertEqual(kv.get("llu.patient"), "aaaa1111-0000-4000-8000-000000000001")
        clk.t += 2 * 3600
        let h2 = FakeHttp().on("/llu/connections", 200, fx("llu_connections.json")).on("/llu/connections/aaaa1111-0000-4000-8000-000000000001/graph", 200, fx("llu_graph.json"))
        _ = await cliente(h2, kv, clk).read(llu(), force: false)
        XCTAssertTrue(h2.llamadas[1].url.contains("aaaa1111"))
        XCTAssertThrowsError(try dc.elegirLlu("../x"))
    }

    func testSensor() {
        let t = NOW
        var d = Json.obj(Json.parse("{\"connection\":{\"sensor\":{\"sn\":\"X\",\"a\":\(t - 9 * 86400)}}}"))
        XCTAssertEqual(LibreLinkUp.sensorStartOf(d, Json.obj(d, "connection"), t), t - 9 * 86400)
        d = Json.obj(Json.parse("{\"connection\":{},\"activeSensors\":[{\"sensor\":{\"a\":\(t - 20 * 86400)}},{\"sensor\":{\"a\":\(t - 3 * 86400)}}]}"))
        XCTAssertEqual(LibreLinkUp.sensorStartOf(d, Json.obj(d, "connection"), t), t - 3 * 86400)
        d = Json.obj(Json.parse("{\"connection\":{\"sensor\":{\"a\":\(t - 40 * 86400)}}}"))
        XCTAssertNil(LibreLinkUp.sensorStartOf(d, Json.obj(d, "connection"), t))
        d = Json.obj(Json.parse("{\"connection\":{\"sensor\":{\"a\":\(t + 86400)}}}"))
        XCTAssertNil(LibreLinkUp.sensorStartOf(d, Json.obj(d, "connection"), t))
        XCTAssertEqual(Reading.sensorStartValido(Double(t - 86400) * 1000, t), t - 86400)
        XCTAssertNil(LibreLinkUp.sensorStartOf(nil, nil, t))
    }

    func testHorasDeLibreLinkUp() {
        XCTAssertEqual(LluTime.parseUtc("11/19/2026 11:05:00 PM"), 1795129500)
        XCTAssertEqual(LluTime.parseUtc("2/31/2026 1:00:00 AM"), nil, "31 de febrero")
        XCTAssertEqual(LluTime.parseUtc("13/1/2026 1:00:00 AM"), nil)
        XCTAssertEqual(LluTime.parseUtc("1/1/2026 13:00:00 PM"), nil)
        XCTAssertEqual(LluTime.parseUtc("1/1/2026 12:00:00 AM"), LluTime.parseUtc("1/1/2026 0:00:00"))
        XCTAssertEqual(LluTime.formatUtc(1795129500), "11/19/2026 11:05:00 PM")
        // Desfase imposible entre la hora local y la de fábrica: la lectura se descarta
        let m: JObj = ["FactoryTimestamp": "11/19/2026 11:05:00 PM", "Timestamp": "11/19/2026 11:12:00 PM"]
        XCTAssertNil(LibreLinkUp.timeOf(m, TimeZone(identifier: "UTC")!, NOW))
        let ok: JObj = ["FactoryTimestamp": "11/19/2026 11:05:00 PM", "Timestamp": "11/19/2026 8:05:00 PM"]
        XCTAssertEqual(LibreLinkUp.timeOf(ok, TimeZone(identifier: "UTC")!, NOW), 1795129500)
        // Solo la hora local, en el futuro: no se usa
        let fut: JObj = ["Timestamp": "11/20/2026 8:05:00 PM"]
        XCTAssertNil(LibreLinkUp.timeOf(fut, TimeZone(identifier: "America/Santiago")!, NOW))
    }

    func testNumerosEnormesNoCaen() {
        XCTAssertNil(Trend.fromLibre(1e300))
        XCTAssertEqual(Json.bool(["x": 1e300], "x"), true)
        XCTAssertNil(Json.entero(1e300))
        XCTAssertNil(Json.num(["x": "NaN"], "x"))
        XCTAssertNil(Json.num(["x": "0x10"], "x"))
        XCTAssertNil(Json.num(["x": true], "x"), "un booleano no es número")
        XCTAssertEqual(Json.num(["x": "5.4"], "x"), 5.4)
    }
}
