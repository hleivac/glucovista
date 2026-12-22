import Foundation
import XCTest
@testable import GlucoCore

let NOW: Int64 = 1795129620   // 2026-11-19 23:07:00 UTC (el mismo de CoreTest.java)

/// Los mismos archivos de ejemplo que usan las pruebas de Android.
func fx(_ nombre: String) -> String {
    let aqui = URL(fileURLWithPath: #filePath)
    let raiz = aqui.deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    let f = raiz.appendingPathComponent("android/tests/fixtures/" + nombre)
    return (try? String(contentsOf: f, encoding: .utf8)) ?? { XCTFail("falta \(f.path)"); return "" }()
}

final class Reloj: @unchecked Sendable {
    var t: Int64 = NOW
}

struct Llamada { let metodo: String, url: String, cabeceras: [String: String], cuerpo: String? }

/// Transporte simulado con guion: {fragmento de URL, código, cuerpo | "!io"}.
final class FakeHttp: Transporte, @unchecked Sendable {
    var guion: [(String, Int, String)] = []
    var llamadas: [Llamada] = []
    private let lock = NSLock()
    var espera: UInt64 = 5_000_000

    @discardableResult func on(_ frag: String, _ code: Int, _ body: String) -> FakeHttp { guion.append((frag, code, body)); return self }

    private func siguiente(_ m: String, _ u: String, _ h: [String: String], _ b: String?) throws -> (Int, String) {
        lock.lock(); defer { lock.unlock() }
        llamadas.append(Llamada(metodo: m, url: u, cabeceras: h, cuerpo: b))
        let ds = u.contains("/api/v1/devicestatus.json")
        if ds && (guion.isEmpty || !guion[0].0.contains("devicestatus")) { return (404, "Not found") }
        guard !guion.isEmpty else { XCTFail("Petición inesperada: \(m) \(u)"); throw ErrorRed.otro }
        let s = guion.removeFirst()
        if !u.contains(s.0) { XCTFail("Se esperaba \(s.0) y llegó \(u)") }
        if s.2 == "!io" { throw ErrorRed.otro }
        return (s.1, s.2)
    }

    func send(_ m: String, _ u: String, _ h: [String: String], _ b: String?) async throws -> Respuesta {
        let (c, body) = try siguiente(m, u, h, b)
        try? await Task.sleep(nanoseconds: espera)
        return Respuesta(c, body)
    }
}

func llu() -> Settings {
    let s = Settings()
    s.source = "llu"; s.lluEmail = "seguidor@ejemplo.cl"; s.lluPassword = "secreta"; s.lluRegion = "auto"
    return s
}

func cliente(_ h: Transporte, _ kv: KeyValue = MemoriaKV(), _ reloj: Reloj = Reloj(), historial: Historial? = nil) -> DataClient {
    DataClient(http: h, sesion: kv, historial: historial, reloj: { reloj.t }, zona: { TimeZone(identifier: "America/Santiago")! })
}

func iso(_ t: Int64) -> String {
    let f = DateFormatter()
    f.locale = Locale(identifier: "en_US_POSIX")
    f.timeZone = TimeZone(identifier: "UTC")
    f.dateFormat = "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'"
    return f.string(from: Date(timeIntervalSince1970: TimeInterval(t)))
}
