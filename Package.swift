// swift-tools-version:5.9
import PackageDescription

// SuiKit is ksui's Apple framework. Until it is published, point CODEGEN_SUIKIT_PATH at the
// package that `./gradlew :suikit:assembleSuiKitSwiftPackage` writes in a ksui checkout.
let suiKitPath = Context.environment["CODEGEN_SUIKIT_PATH"] ?? "../ksui/suikit/build/swiftpm/SuiKit"

let package = Package(
  name: "codegen",
  platforms: [.iOS(.v15), .macOS(.v12)],
  products: [.library(name: "CodegenSuiRuntime", targets: ["CodegenSuiRuntime"])],
  dependencies: [.package(path: suiKitPath)],
  targets: [
    .target(
      name: "CodegenSuiRuntime",
      dependencies: [.product(name: "SuiKit", package: "SuiKit")],
      path: "swift/Sources/CodegenSuiRuntime"
    ),
    .testTarget(
      name: "CodegenSuiRuntimeTests",
      dependencies: ["CodegenSuiRuntime"],
      path: "swift/Tests/CodegenSuiRuntimeTests"
    ),
  ]
)
