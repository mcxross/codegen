// swift-tools-version:5.9
import PackageDescription

// SuiKit comes from ksui's Swift package. CODEGEN_KSUI_PATH uses a ksui checkout instead, which must
// be in a directory named ksui; add SUIKIT_LOCAL_BUILD=1 to use that checkout's own SuiKit build.
let ksui: Package.Dependency =
  if let path = Context.environment["CODEGEN_KSUI_PATH"] {
    .package(path: path)
  } else {
    .package(url: "https://github.com/mcxross/ksui", exact: "3.1.0-SNAPSHOT.137")
  }

let package = Package(
  name: "codegen",
  platforms: [.iOS(.v15), .macOS(.v12)],
  products: [.library(name: "CodegenSuiRuntime", targets: ["CodegenSuiRuntime"])],
  dependencies: [ksui],
  targets: [
    .target(
      name: "CodegenSuiRuntime",
      dependencies: [.product(name: "SuiKit", package: "ksui")],
      path: "swift/Sources/CodegenSuiRuntime"
    ),
    .testTarget(
      name: "CodegenSuiRuntimeTests",
      dependencies: ["CodegenSuiRuntime"],
      path: "swift/Tests/CodegenSuiRuntimeTests"
    ),
  ]
)
