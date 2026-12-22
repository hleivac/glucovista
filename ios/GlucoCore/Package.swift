// swift-tools-version:5.9
// Núcleo de GlucoVista para iPhone: datos, ajustes y puente con la interfaz.
// Sin UIKit ni WebKit, para poder compilarlo y probarlo también en Linux (swift test).
import PackageDescription

let package = Package(
    name: "GlucoCore",
    platforms: [.iOS(.v16), .macOS(.v13)],
    products: [.library(name: "GlucoCore", targets: ["GlucoCore"])],
    targets: [
        .target(name: "GlucoCore"),
        .testTarget(name: "GlucoCoreTests", dependencies: ["GlucoCore"])
    ]
)
