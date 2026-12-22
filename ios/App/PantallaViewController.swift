import UIKit
import WebKit
import WidgetKit
import GlucoCore

/// La misma interfaz que Android (web/), dentro de un WKWebView. La página habla con el código
/// nativo por prompt("gv:{…}") (ver web/datos.js): WKWebView no tiene llamadas síncronas y el
/// panel de texto de WKUIDelegate sí lo es. Solo se atiende a la página propia de la app.
final class PantallaViewController: UIViewController, WKUIDelegate, WKNavigationDelegate {
    private var web: WKWebView!
    private var puente: Puente!
    private var dirWeb: URL!
    private var ultimoAvisoWidgets = Date.distantPast
    private var recargaAgendada = false

    override var prefersStatusBarHidden: Bool { true }
    override var prefersHomeIndicatorAutoHidden: Bool { true }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .black

        puente = Puente(almacenes: Compartido.almacenes(), http: TransporteURLSession(),
                        resolver: { [weak self] id, json in self?.responder(id, json) },
                        infoEquipo: { [weak self] in self?.infoEquipo() ?? [:] },
                        avisarWidgets: { [weak self] in self?.avisarWidgets() })
        puente.datos.escucha = { r, ident in if r.ok { Compartido.guardarUltima(r, identidad: ident) } }

        let cfg = WKWebViewConfiguration()
        let marca = WKUserScript(source: "window.GlucoVistaIOS = true;", injectionTime: .atDocumentStart, forMainFrameOnly: true)
        cfg.userContentController.addUserScript(marca)
        cfg.preferences.javaScriptCanOpenWindowsAutomatically = false
        cfg.websiteDataStore = .nonPersistent()          // la página no guarda nada propio: todo pasa por el puente
        cfg.allowsInlineMediaPlayback = false
        cfg.dataDetectorTypes = []
        web = WKWebView(frame: view.bounds, configuration: cfg)
        web.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        web.uiDelegate = self
        web.navigationDelegate = self
        web.isOpaque = false
        web.backgroundColor = .black
        web.scrollView.backgroundColor = .black
        web.scrollView.bounces = false
        web.allowsLinkPreview = false
        if #available(iOS 16.4, *) { web.isInspectable = false }
        view.addSubview(web)
        NotificationCenter.default.addObserver(self, selector: #selector(alVolver), name: UIApplication.willEnterForegroundNotification, object: nil)
        NotificationCenter.default.addObserver(self, selector: #selector(alSalir), name: UIApplication.didEnterBackgroundNotification, object: nil)

        guard let index = Bundle.main.url(forResource: "index", withExtension: "html", subdirectory: "web") else { return }
        dirWeb = index.deletingLastPathComponent().standardizedFileURL
        web.loadFileURL(index, allowingReadAccessTo: dirWeb)
    }

    override func traitCollectionDidChange(_ previous: UITraitCollection?) {
        super.traitCollectionDidChange(previous)
        // El modo «automático» de la interfaz sigue al sistema: que vuelva a preguntar.
        let oscuro = traitCollection.userInterfaceStyle == .dark
        web?.evaluateJavaScript("window.GV&&GV.nativeEvent('modo-sistema'," + (oscuro ? "true" : "false") + ")", completionHandler: nil)
    }

    /// Como onResume/onPause de Android: sin consultas mientras la app no está a la vista.
    @objc private func alVolver() { web?.evaluateJavaScript("window.GV&&GV.setPolling(true)", completionHandler: nil) }
    @objc private func alSalir() { web?.evaluateJavaScript("window.GV&&GV.setPolling(false)", completionHandler: nil) }

    private func infoEquipo() -> JObj {
        let b = view.window?.windowScene?.screen.bounds ?? view.bounds
        let esc = view.window?.windowScene?.screen.scale ?? 2
        return ["systemDark": traitCollection.userInterfaceStyle == .dark,
                "screenW": Int(b.width * esc), "screenH": Int(b.height * esc), "density": Double(esc),
                "sdk": Int(UIDevice.current.systemVersion.split(separator: ".").first ?? "0") ?? 0]
    }

    private func responder(_ id: String, _ json: String) {
        let js = "window.GVNativo&&GVNativo.resolver(" + Json.write(id) + "," + json + ")"
        DispatchQueue.main.async { [weak self] in self?.web.evaluateJavaScript(js, completionHandler: nil) }
    }

    /// Recarga los widgets como mucho cada 30 s; lo que llegue dentro de ese plazo se agenda para
    /// el final del plazo (no se pierde la lectura nueva que sigue a un cambio de persona).
    private func avisarWidgets() {
        DispatchQueue.main.async { [weak self] in
            guard let self = self else { return }
            if self.puente.ajustes().missingForSource() != nil { Compartido.borrarUltima() }
            if self.recargaAgendada { return }
            let espera = 30 - Date().timeIntervalSince(self.ultimoAvisoWidgets)
            if espera <= 0 {
                self.ultimoAvisoWidgets = Date()
                WidgetCenter.shared.reloadAllTimelines()
                return
            }
            self.recargaAgendada = true
            DispatchQueue.main.asyncAfter(deadline: .now() + espera) { [weak self] in
                guard let self = self else { return }
                self.recargaAgendada = false
                self.ultimoAvisoWidgets = Date()
                WidgetCenter.shared.reloadAllTimelines()
            }
        }
    }

    // MARK: - ¿Es nuestra página?
    private func esPropia(_ frame: WKFrameInfo) -> Bool {
        guard frame.isMainFrame, let u = frame.request.url, u.isFileURL, let dir = dirWeb else { return false }
        return u.standardizedFileURL.path.hasPrefix(dir.path + "/")
    }

    // MARK: - WKUIDelegate: el puente
    func webView(_ webView: WKWebView, runJavaScriptTextInputPanelWithPrompt prompt: String, defaultText: String?,
                 initiatedByFrame frame: WKFrameInfo, completionHandler: @escaping (String?) -> Void) {
        guard esPropia(frame), prompt.hasPrefix("gv:"), prompt.count < 64 * 1024,
              let o = Json.obj(Json.parse(String(prompt.dropFirst(3)))),
              let m = o["m"] as? String, let a = o["a"] as? [Any] else { completionHandler(nil); return }
        completionHandler(puente.llamar(m, a))
    }

    func webView(_ webView: WKWebView, runJavaScriptAlertPanelWithMessage message: String,
                 initiatedByFrame frame: WKFrameInfo, completionHandler: @escaping () -> Void) {
        completionHandler()
    }

    func webView(_ webView: WKWebView, runJavaScriptConfirmPanelWithMessage message: String,
                 initiatedByFrame frame: WKFrameInfo, completionHandler: @escaping (Bool) -> Void) {
        completionHandler(false)
    }

    func webView(_ webView: WKWebView, createWebViewWith configuration: WKWebViewConfiguration,
                 for navigationAction: WKNavigationAction, windowFeatures: WKWindowFeatures) -> WKWebView? {
        nil
    }

    // MARK: - WKNavigationDelegate: solo la página propia; los enlaces https se abren en Safari
    func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction,
                 decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
        guard let u = action.request.url else { decisionHandler(.cancel); return }
        if u.isFileURL, let dir = dirWeb, u.standardizedFileURL.path.hasPrefix(dir.path + "/") {
            decisionHandler(.allow)
            return
        }
        if u.scheme?.lowercased() == "https", action.navigationType == .linkActivated {
            UIApplication.shared.open(u)
        }
        decisionHandler(.cancel)
    }

    func webViewWebContentProcessDidTerminate(_ webView: WKWebView) {
        webView.reload()   // iOS cerró el proceso de la página (memoria): volver a cargarla
    }
}
