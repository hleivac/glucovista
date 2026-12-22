import Foundation
import Security
import GlucoCore

/// Lo que comparten la app y el widget: el grupo de la app (ajustes, última lectura) y el Llavero
/// (correo, contraseña, dirección, token y sesión). Los identificadores vienen del Info.plist,
/// donde los pone project.yml, para cambiarlos en un solo lugar.
enum Compartido {
    static var grupoApp: String { Bundle.main.object(forInfoDictionaryKey: "GVAppGroup") as? String ?? "group.com.glucovista.app" }
    /// Grupo del Llavero compartido con el widget. Sin firma (simulador) no existe: se usa el propio de la app.
    static let grupoLlavero: String? = {
        guard let g = Bundle.main.object(forInfoDictionaryKey: "GVKeychainGroup") as? String, !g.isEmpty, !g.hasPrefix("$("),
              let equipo = g.split(separator: ".").first, equipo.count == 10 else { return nil }
        let q: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: "glucovista.prueba",
                                kSecAttrAccessGroup as String: g, kSecMatchLimit as String: kSecMatchLimitOne]
        return SecItemCopyMatching(q as CFDictionary, nil) == errSecMissingEntitlement ? nil : g
    }()

    static var defaults: UserDefaults { UserDefaults(suiteName: grupoApp) ?? .standard }

    static func almacenes() -> Almacenes {
        Almacenes(config: DefaultsKV(defaults, prefijo: "cfg."),
                  secretos: LlaveroKV(servicio: "glucovista.ajustes"),
                  sesion: LlaveroKV(servicio: "glucovista.sesion"),
                  estado: DefaultsKV(defaults, prefijo: "est."),
                  historial: ArchivoKV.historial,
                  familia: LlaveroKV(servicio: "glucovista.familia"))
    }

    static func ajustes() -> Settings {
        let a = almacenes()
        return Settings.load(a.config, secretos: a.secretos)
    }

    // MARK: - Última lectura para el widget (solo 3 h, sin la historia larga)
    // En un archivo protegido y fuera de las copias de iCloud, como el historial, y atada a la
    // cuenta/persona: el widget nunca muestra la lectura de otra persona como si fuera la actual.
    static let archivoWidget = ArchivoKV(nombre: "widget.json")

    static func guardarUltima(_ r: Reading, identidad: String) {
        var c = r
        let desde = r.fetchedAt - 3 * 3600
        c.history = r.history.filter { $0.t >= desde }
        guard let d = try? JSONEncoder().encode(c), let j = String(data: d, encoding: .utf8) else { return }
        archivoWidget.put("ultima", j)
        archivoWidget.put("identidad", Hash.sha256Hex(identidad))
    }

    static func ultima(identidad: String) -> Reading? {
        guard archivoWidget.get("identidad") == Hash.sha256Hex(identidad),
              let j = archivoWidget.get("ultima") else { return nil }
        return try? JSONDecoder().decode(Reading.self, from: Data(j.utf8))
    }

    static func borrarUltima() { archivoWidget.remove("ultima"); archivoWidget.remove("identidad") }
}

/// Ajustes no sensibles en UserDefaults del grupo de la app.
final class DefaultsKV: KeyValue {
    let d: UserDefaults, prefijo: String
    init(_ d: UserDefaults, prefijo: String) { self.d = d; self.prefijo = prefijo }
    func get(_ k: String) -> String? { d.string(forKey: prefijo + k) }
    func put(_ k: String, _ v: String?) { if let v = v { d.set(v, forKey: prefijo + k) } else { d.removeObject(forKey: prefijo + k) } }
    func remove(_ k: String) { d.removeObject(forKey: prefijo + k) }
}

/// Secretos en el Llavero: solo en este equipo (no van a copias de iCloud) y disponibles
/// después del primer desbloqueo, para que el widget pueda consultar con el teléfono bloqueado.
/// Sin caché: la app y el widget escriben la sesión desde procesos distintos.
/// después del primer desbloqueo, para que el widget pueda consultar con el teléfono bloqueado.
final class LlaveroKV: KeyValue {
    let servicio: String
    init(servicio: String) { self.servicio = servicio }

    private func base(_ k: String) -> [String: Any] {
        var q: [String: Any] = [kSecClass as String: kSecClassGenericPassword,
                                kSecAttrService as String: servicio,
                                kSecAttrAccount as String: k]
        if let g = Compartido.grupoLlavero { q[kSecAttrAccessGroup as String] = g }
        return q
    }

    func get(_ k: String) -> String? {
        var q = base(k)
        q[kSecReturnData as String] = true
        q[kSecMatchLimit as String] = kSecMatchLimitOne
        var out: AnyObject?
        let st = SecItemCopyMatching(q as CFDictionary, &out)
        return st == errSecSuccess ? (out as? Data).flatMap { String(data: $0, encoding: .utf8) } : nil
    }

    func put(_ k: String, _ v: String?) {
        guard let v = v else { remove(k); return }
        let datos = Data(v.utf8)
        let upd: [String: Any] = [kSecValueData as String: datos,
                                  kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly]
        if SecItemUpdate(base(k) as CFDictionary, upd as CFDictionary) == errSecItemNotFound {
            var q = base(k)
            for (a, b) in upd { q[a] = b }
            SecItemAdd(q as CFDictionary, nil)
        }
    }

    func remove(_ k: String) {
        SecItemDelete(base(k) as CFDictionary)
    }
}

/// Historial guardado: un archivo del grupo de la app con protección de datos de iOS
/// (cifrado por el sistema; no se puede leer hasta el primer desbloqueo) y fuera de las copias de iCloud.
final class ArchivoKV: KeyValue {
    static let historial = ArchivoKV(nombre: "historial.json")

    let url: URL?
    private let lock = NSLock()

    init(nombre: String) {
        let dir = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: Compartido.grupoApp)
            ?? FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
        url = dir?.appendingPathComponent(nombre)
    }

    private func cargar() -> [String: String] {
        guard let u = url, let d = try? Data(contentsOf: u), let x = try? JSONDecoder().decode([String: String].self, from: d) else { return [:] }
        return x
    }

    private func escribir(_ x: [String: String]) {
        guard var u = url else { return }
        if x.isEmpty { try? FileManager.default.removeItem(at: u); return }
        guard let d = try? JSONEncoder().encode(x) else { return }
        try? FileManager.default.createDirectory(at: u.deletingLastPathComponent(), withIntermediateDirectories: true)
        try? d.write(to: u, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
        var rv = URLResourceValues()
        rv.isExcludedFromBackup = true
        try? u.setResourceValues(rv)
    }

    func get(_ k: String) -> String? { lock.lock(); defer { lock.unlock() }; return cargar()[k] }
    func put(_ k: String, _ v: String?) {
        lock.lock(); defer { lock.unlock() }
        var x = cargar(); x[k] = v; escribir(x)
    }
    func remove(_ k: String) { put(k, nil) }
}
