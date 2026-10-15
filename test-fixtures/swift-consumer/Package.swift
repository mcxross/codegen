// swift-tools-version:5.9
import PackageDescription

// Builds the Swift packages generated from the recorded corpus and checks that their transactions
// match the generated Kotlin byte for byte. Run `./gradlew :consumer-fixture:verifySwiftSui`.
let corpus = "../../build/generated-swift-corpus/sui"

let package = Package(
  name: "SwiftConsumer",
  platforms: [.iOS(.v15), .macOS(.v12)],
  dependencies: [
    .package(path: "../.."),
    .package(path: "\(corpus)/deepbook/swift/SuiDeepbook"),
    .package(path: "\(corpus)/framework/swift/SuiFramework"),
    .package(path: "\(corpus)/ptb_oracle/swift/SuiPtbOracle"),
    .package(path: "\(corpus)/stdlib/swift/SuiStdlib"),
  ],
  targets: [
    .testTarget(
      name: "SwiftConsumerTests",
      dependencies: [
        .product(name: "CodegenSuiRuntime", package: "codegen"),
        .product(name: "SuiDeepbook", package: "SuiDeepbook"),
        .product(name: "SuiFramework", package: "SuiFramework"),
        .product(name: "SuiPtbOracle", package: "SuiPtbOracle"),
        .product(name: "SuiStdlib", package: "SuiStdlib"),
      ]
    )
  ]
)
