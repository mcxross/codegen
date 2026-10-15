import Foundation
import XCTest

/// The base64 transaction bytes the generated Kotlin wrote for `name`.
///
/// `./gradlew :consumer-fixture:prepareSwiftReference` writes them under `build/swift-reference`;
/// `CODEGEN_SWIFT_REFERENCE` overrides the directory.
func reference(_ name: String) throws -> String {
  let repositoryRoot = URL(fileURLWithPath: #filePath)
    .deletingLastPathComponent()
    .deletingLastPathComponent()
    .deletingLastPathComponent()
    .deletingLastPathComponent()
    .deletingLastPathComponent()
  let directory =
    ProcessInfo.processInfo.environment["CODEGEN_SWIFT_REFERENCE"]
    ?? repositoryRoot.appendingPathComponent("build/swift-reference").path
  let file = URL(fileURLWithPath: directory).appendingPathComponent("\(name).b64")
  guard let text = try? String(contentsOf: file, encoding: .utf8) else {
    XCTFail("Missing \(file.path); run ./gradlew :consumer-fixture:prepareSwiftReference")
    return ""
  }
  return text.trimmingCharacters(in: .whitespacesAndNewlines)
}
