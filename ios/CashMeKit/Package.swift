// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "CashMeKit",
    defaultLocalization: "pt",
    platforms: [.iOS(.v17), .macOS(.v14)],
    products: [
        .library(name: "CashMeCore", targets: ["CashMeCore"]),
    ],
    dependencies: [
        .package(url: "https://github.com/apple/swift-openapi-generator", from: "1.10.0"),
        .package(url: "https://github.com/apple/swift-openapi-runtime", from: "1.8.0"),
        .package(url: "https://github.com/apple/swift-openapi-urlsession", from: "1.1.0"),
        .package(url: "https://github.com/apple/swift-http-types", from: "1.3.0"),
    ],
    targets: [
        // Cliente gerado do OpenAPI da API (Sources/CashMeAPI/openapi.json).
        .target(
            name: "CashMeAPI",
            dependencies: [
                .product(name: "OpenAPIRuntime", package: "swift-openapi-runtime"),
            ],
            plugins: [
                .plugin(name: "OpenAPIGenerator", package: "swift-openapi-generator"),
            ]
        ),
        // Modelos do app, sessão (tokens + refresh) e formatação de dinheiro e datas. Sem UI: compila no Linux.
        .target(
            name: "CashMeCore",
            dependencies: [
                "CashMeAPI",
                .product(name: "OpenAPIRuntime", package: "swift-openapi-runtime"),
                .product(name: "OpenAPIURLSession", package: "swift-openapi-urlsession"),
                .product(name: "HTTPTypes", package: "swift-http-types"),
            ]
        ),
        .testTarget(
            name: "CashMeCoreTests",
            dependencies: [
                "CashMeCore",
                "CashMeAPI",
                .product(name: "OpenAPIRuntime", package: "swift-openapi-runtime"),
                .product(name: "HTTPTypes", package: "swift-http-types"),
            ]
        ),
    ]
)
