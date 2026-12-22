import WidgetKit
import SwiftUI
import GlucoCore

/// Widgets de GlucoVista: pantalla de inicio (chico y mediano con gráfico) y pantalla bloqueada.
/// Usan la última lectura de la app si es reciente; si no, consultan ellos mismos con la misma
/// cuenta (Llavero compartido). iOS decide cuándo refrescarlos (aprox. cada 15 min).
struct Entrada: TimelineEntry {
    let date: Date
    let lectura: Reading?
    let ajustes: Settings
    let sinCuenta: Bool
}

struct Proveedor: TimelineProvider {
    func placeholder(in context: Context) -> Entrada {
        var r = Reading(); r.ok = true; r.mgdl = 112; r.trend = 0; r.time = Int64(Date().timeIntervalSince1970); r.patient = "Trini"
        return Entrada(date: Date(), lectura: r, ajustes: Settings(), sinCuenta: false)
    }

    func getSnapshot(in context: Context, completion: @escaping (Entrada) -> Void) {
        if context.isPreview { completion(placeholder(in: context)); return }
        let s = Compartido.ajustes()
        let dc = DataClient(http: TransporteURLSession(), sesion: Compartido.almacenes().sesion, historial: nil)
        completion(Entrada(date: Date(), lectura: Compartido.ultima(identidad: dc.identidadHistorial(s)), ajustes: s,
                           sinCuenta: s.missingForSource() != nil))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<Entrada>) -> Void) {
        Task {
            let s = Compartido.ajustes()
            var r: Reading? = nil
            if s.missingForSource() == nil {
                let dc = DataClient(http: TransporteURLSession(), sesion: Compartido.almacenes().sesion, historial: nil)
                let ident = dc.identidadHistorial(s)
                let ahora = Int64(Date().timeIntervalSince1970)
                if let u = Compartido.ultima(identidad: ident), u.ok, ahora - u.fetchedAt < 120 {
                    r = u
                } else {
                    let nueva = await dc.read(s, force: false)
                    if nueva.ok { Compartido.guardarUltima(nueva, identidad: ident); r = nueva }
                    else { r = Compartido.ultima(identidad: ident) ?? nueva }
                }
            }
            // Entradas cada 5 min: la edad avanza y el número pasa a gris cuando el dato envejece.
            let ahora = Date()
            let entradas = (0..<4).map { i in
                Entrada(date: ahora.addingTimeInterval(Double(i) * 300), lectura: r, ajustes: s, sinCuenta: s.missingForSource() != nil)
            }
            completion(Timeline(entries: entradas, policy: .after(ahora.addingTimeInterval(15 * 60))))
        }
    }
}

// MARK: - Vistas

extension Color {
    init(rgb: UInt32) {
        self.init(red: Double((rgb >> 16) & 0xff) / 255, green: Double((rgb >> 8) & 0xff) / 255, blue: Double(rgb & 0xff) / 255)
    }
}

struct Datos {
    let e: Entrada
    var ahora: Int64 { Int64(e.date.timeIntervalSince1970) }
    var estado: Int { Rangos.estado(e.lectura, e.ajustes, ahora) }
    var color: Color { Color(rgb: Rangos.colores(e.ajustes)[estado]) }
    var valor: String { WidgetTexto.textoValor(e.lectura?.mgdl, e.ajustes.units) }
    var flecha: String { estado == Rangos.STALE ? "" : Trend.arrow(e.lectura?.trend) }
    var nombre: String {
        let n = e.ajustes.patientName.isEmpty ? (e.lectura?.patient ?? "") : e.ajustes.patientName
        return WidgetTexto.primerNombre(n)
    }
    var hora: String {
        guard let t = e.lectura?.time else { return "" }
        let f = DateFormatter(); f.dateFormat = "HH:mm"
        return f.string(from: Date(timeIntervalSince1970: TimeInterval(t)))
    }
}

struct Fondo: ViewModifier {
    func body(content: Content) -> some View {
        if #available(iOSApplicationExtension 17.0, *) {
            content.containerBackground(for: .widget) { Color(rgb: 0x0E1513) }
        } else {
            content.padding().background(Color(rgb: 0x0E1513))
        }
    }
}

struct Chico: View {
    let d: Datos
    var body: some View {
        let cab = WidgetTexto.cabecera(d.e.lectura, d.estado, d.ahora, d.nombre, d.hora, false)
        VStack(alignment: .leading, spacing: 2) {
            HStack {
                Text(cab.0).font(.caption.weight(.semibold)).foregroundColor(cab.1.isEmpty && d.estado != Rangos.STALE ? d.color : .white.opacity(0.75))
                Spacer()
                Text(cab.1).font(.caption2).foregroundColor(.white.opacity(0.6))
            }
            Spacer(minLength: 0)
            HStack(alignment: .firstTextBaseline, spacing: 4) {
                Text(d.valor).font(.system(size: 46, weight: .bold, design: .rounded)).minimumScaleFactor(0.5).lineLimit(1)
                Text(d.flecha).font(.system(size: 26, weight: .semibold))
            }
            .foregroundColor(d.color)
            Text(WidgetTexto.pie(d.e.lectura, d.estado, d.ahora, d.e.ajustes.units, false))
                .font(.caption).foregroundColor(.white.opacity(0.7)).lineLimit(1).minimumScaleFactor(0.7)
        }
    }
}

struct Grafico: View {
    let d: Datos
    var body: some View {
        GeometryReader { g in
            let pts = (d.e.lectura?.history ?? []).filter { $0.t >= d.ahora - 3 * 3600 }
            let lo = 40.0, hi = 300.0
            let x0 = Double(d.ahora - 3 * 3600)
            // Banda del rango objetivo, detrás de la línea
            let yA = (1 - (Double(d.e.ajustes.high) - lo) / (hi - lo)) * g.size.height
            let yB = (1 - (Double(d.e.ajustes.low) - lo) / (hi - lo)) * g.size.height
            Rectangle().fill(Color.white.opacity(0.06)).frame(height: max(0, yB - yA)).offset(y: yA)
            Path { p in
                for (i, q) in pts.enumerated() {
                    let x = (Double(q.t) - x0) / (3 * 3600) * g.size.width
                    let y = (1 - (min(hi, max(lo, Double(q.v))) - lo) / (hi - lo)) * g.size.height
                    if i == 0 { p.move(to: CGPoint(x: x, y: y)) } else { p.addLine(to: CGPoint(x: x, y: y)) }
                }
            }
            .stroke(d.color, style: StrokeStyle(lineWidth: 2.5, lineCap: .round, lineJoin: .round))
        }
    }
}

struct Mediano: View {
    let d: Datos
    var body: some View {
        let cab = WidgetTexto.cabecera(d.e.lectura, d.estado, d.ahora, d.nombre, d.hora, true)
        HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                Text(cab.0).font(.caption.weight(.semibold)).foregroundColor(.white.opacity(0.75)).lineLimit(1)
                Spacer(minLength: 0)
                HStack(alignment: .firstTextBaseline, spacing: 4) {
                    Text(d.valor).font(.system(size: 44, weight: .bold, design: .rounded)).minimumScaleFactor(0.5).lineLimit(1)
                    Text(d.flecha).font(.system(size: 24, weight: .semibold))
                }.foregroundColor(d.color)
                Text(WidgetTexto.pie(d.e.lectura, d.estado, d.ahora, d.e.ajustes.units, true))
                    .font(.caption).foregroundColor(.white.opacity(0.7)).lineLimit(1)
            }
            .frame(maxWidth: 140, alignment: .leading)
            Grafico(d: d)
        }
    }
}

struct Bloqueo: View {
    let d: Datos
    @Environment(\.widgetFamily) var familia
    var body: some View {
        switch familia {
        case .accessoryCircular:
            VStack(spacing: 0) {
                Text(d.valor).font(.system(size: 20, weight: .bold, design: .rounded)).minimumScaleFactor(0.5)
                Text(d.flecha).font(.system(size: 12))
            }
        case .accessoryInline:
            Text("\(d.valor) \(d.flecha) · \(WidgetTexto.edadCorta(d.e.lectura, d.ahora))")
        default:
            VStack(alignment: .leading, spacing: 0) {
                HStack(alignment: .firstTextBaseline, spacing: 4) {
                    Text(d.valor).font(.system(size: 28, weight: .bold, design: .rounded))
                    Text(d.flecha).font(.system(size: 18, weight: .semibold))
                    Spacer()
                }
                Text(WidgetTexto.pie(d.e.lectura, d.estado, d.ahora, d.e.ajustes.units, false)).font(.caption).lineLimit(1)
            }
        }
    }
}

struct VistaWidget: View {
    let e: Entrada
    @Environment(\.widgetFamily) var familia
    var body: some View {
        let d = Datos(e: e)
        Group {
            if e.sinCuenta {
                Text("Abre GlucoVista para elegir la cuenta").font(.caption).foregroundColor(.white.opacity(0.8))
            } else {
                switch familia {
                case .systemMedium: Mediano(d: d)
                case .accessoryCircular, .accessoryRectangular, .accessoryInline: Bloqueo(d: d)
                default: Chico(d: d)
                }
            }
        }
        .modifier(Fondo())
        .foregroundColor(.white)
    }
}

@main
struct GlucoWidgets: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "GlucoVista", provider: Proveedor()) { e in VistaWidget(e: e) }
            .configurationDisplayName("Glucosa")
            .description("La última glucosa, con su tendencia y cuánto cambió en 5 minutos.")
            .supportedFamilies([.systemSmall, .systemMedium, .accessoryCircular, .accessoryRectangular, .accessoryInline])
    }
}
