import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

public struct Respuesta {
    public let code: Int
    public let body: String
    public init(_ code: Int, _ body: String?) { self.code = code; self.body = body ?? "" }
}

/// Errores de red con el mismo trato que en Android (sin conexión, plazo, certificado, otro).
public enum ErrorRed: Error {
    case sinConexion, plazo, certificado, otro, demasiadoGrande, tokenPorHttp
}

/// Transporte HTTP intercambiable (real en la app, simulado en las pruebas).
public protocol Transporte: AnyObject {
    func send(_ metodo: String, _ url: String, _ cabeceras: [String: String], _ cuerpo: String?) async throws -> Respuesta
}

/// Transporte real con URLSession: plazo total por petición, respuesta de a lo más 512 KB,
/// sin caché ni cookies, y sin seguir redirecciones por http:// (el token va en la URL).
public final class TransporteURLSession: Transporte {
    public static let TOTAL_S: TimeInterval = 25
    static let MAX_BODY = 512 * 1024

    private let delegado = Delegado()
    private let sesion: URLSession

    public init() {
        let c = URLSessionConfiguration.ephemeral
        c.timeoutIntervalForRequest = 15
        c.timeoutIntervalForResource = TransporteURLSession.TOTAL_S
        c.requestCachePolicy = .reloadIgnoringLocalCacheData
        c.urlCache = nil
        c.httpCookieStorage = nil
        c.httpShouldSetCookies = false
        sesion = URLSession(configuration: c, delegate: delegado, delegateQueue: nil)
    }

    public func send(_ metodo: String, _ url: String, _ cabeceras: [String: String], _ cuerpo: String?) async throws -> Respuesta {
        try await send(metodo, url, cabeceras, cuerpo, plazo: TransporteURLSession.TOTAL_S)
    }

    public func send(_ metodo: String, _ url: String, _ cabeceras: [String: String], _ cuerpo: String?, plazo: TimeInterval) async throws -> Respuesta {
        guard let u = URL(string: url), let esquema = u.scheme?.lowercased(), esquema == "https" || esquema == "http" else { throw ErrorRed.otro }
        let http = esquema == "http"
        if http && url.contains("token=") && !RedSegura.esLocal(u.host?.replacingOccurrences(of: "[", with: "").replacingOccurrences(of: "]", with: "")) {
            throw ErrorRed.tokenPorHttp
        }
        var req = URLRequest(url: u, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: min(15, plazo))
        req.httpMethod = metodo
        for (k, v) in cabeceras { req.setValue(v, forHTTPHeaderField: k) }
        if let c = cuerpo { req.httpBody = Data(c.utf8) }
        let tarea = sesion.dataTask(with: req)
        let d = delegado
        return try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation { (cont: CheckedContinuation<Respuesta, Error>) in
                d.empezar(tarea, http: http, cont: cont)
                // Plazo total: un servidor que responde a goteo no retiene la consulta.
                DispatchQueue.global().asyncAfter(deadline: .now() + plazo) { d.terminar(tarea, error: ErrorRed.plazo) }
            }
        } onCancel: {
            d.terminar(tarea, error: ErrorRed.otro)
        }
    }

    final class Tarea {
        var datos = Data()
        var respuesta: HTTPURLResponse?
        var cont: CheckedContinuation<Respuesta, Error>?
        var http = false
    }

    final class Delegado: NSObject, URLSessionDataDelegate, @unchecked Sendable {
        private let lock = NSLock()
        private var tareas: [Int: Tarea] = [:]

        private func conCandado<T>(_ f: () -> T) -> T { lock.lock(); defer { lock.unlock() }; return f() }

        func empezar(_ tarea: URLSessionTask, http: Bool, cont: CheckedContinuation<Respuesta, Error>) {
            let t = Tarea()
            t.http = http
            t.cont = cont
            conCandado { tareas[tarea.taskIdentifier] = t }
            tarea.resume()
        }

        func terminar(_ tarea: URLSessionTask, respuesta: Respuesta? = nil, error: Error? = nil) {
            let cont: CheckedContinuation<Respuesta, Error>? = conCandado {
                guard let t = tareas.removeValue(forKey: tarea.taskIdentifier) else { return nil }
                defer { t.cont = nil }
                return t.cont
            }
            guard let c = cont else { return }
            if let r = respuesta { c.resume(returning: r) } else {
                tarea.cancel()
                c.resume(throwing: error ?? ErrorRed.otro)
            }
        }

        /// Agrega datos; devuelve false si la respuesta se pasó del máximo.
        private func agregar(_ id: Int, _ data: Data) -> Bool {
            conCandado {
                guard let t = tareas[id] else { return true }
                t.datos.append(data)
                return t.datos.count <= TransporteURLSession.MAX_BODY
            }
        }

        private func esHttp(_ id: Int) -> Bool { conCandado { tareas[id]?.http ?? true } }

        func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive response: URLResponse,
                        completionHandler: @escaping (URLSession.ResponseDisposition) -> Void) {
            conCandado { tareas[dataTask.taskIdentifier]?.respuesta = response as? HTTPURLResponse }
            completionHandler(.allow)
        }

        func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive data: Data) {
            if !agregar(dataTask.taskIdentifier, data) { terminar(dataTask, error: ErrorRed.demasiadoGrande) }
        }

        func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                        newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {
            // Por http:// no se siguen redirecciones; por https solo hacia https.
            if esHttp(task.taskIdentifier) || request.url?.scheme?.lowercased() != "https" { completionHandler(nil) } else { completionHandler(request) }
        }

        func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
            if let e = error as? URLError {
                switch e.code {
                case .notConnectedToInternet, .cannotFindHost, .dnsLookupFailed, .networkConnectionLost, .cannotConnectToHost:
                    terminar(task, error: ErrorRed.sinConexion)
                case .timedOut:
                    terminar(task, error: ErrorRed.plazo)
                case .serverCertificateUntrusted, .serverCertificateHasBadDate, .serverCertificateNotYetValid,
                     .serverCertificateHasUnknownRoot, .secureConnectionFailed, .clientCertificateRejected:
                    terminar(task, error: ErrorRed.certificado)
                default:
                    terminar(task, error: ErrorRed.otro)
                }
                return
            }
            if error != nil { terminar(task, error: ErrorRed.otro); return }
            let (codigo, datos) = conCandado { (tareas[task.taskIdentifier]?.respuesta?.statusCode ?? 0, tareas[task.taskIdentifier]?.datos ?? Data()) }
            terminar(task, respuesta: Respuesta(codigo, String(decoding: datos, as: UTF8.self)))
        }
    }
}

/// Envuelve un transporte con un plazo común para todas las peticiones de una consulta.
final class ConPlazo: Transporte {
    let base: Transporte
    let fin: Date
    init(_ base: Transporte, segundos: TimeInterval) { self.base = base; self.fin = Date().addingTimeInterval(segundos) }
    func send(_ m: String, _ u: String, _ h: [String: String], _ b: String?) async throws -> Respuesta {
        let resta = fin.timeIntervalSinceNow
        if resta <= 0 { throw ErrorRed.plazo }
        if let real = base as? TransporteURLSession { return try await real.send(m, u, h, b, plazo: min(resta, TransporteURLSession.TOTAL_S)) }
        return try await base.send(m, u, h, b)
    }
}
