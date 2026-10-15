import CodegenSuiRuntime
import Foundation
import SuiPtbOracle
import SuiStdlib
import XCTest

private typealias Oracle = CodegenPtbModule

private let oracleNonce: UInt64 = 2_026_092_801

/// The scenarios of `ORACLE_SCENARIOS` in test-fixtures/consumer/src/commonMain/kotlin/PtbOracle.kt.
private let oracleScenarios = [
  "positive", "encodings", "nested-index", "ambiguous-result", "use-after-move", "unused-ticket",
  "forward-reference", "wrong-type", "assertion", "overflow",
]

/// The generated-Swift version of `oraclePtb`, call for call.
private func oracleTransaction(_ scenario: String) throws -> SuiTransaction {
  let tx = SuiTransaction()
  switch scenario {
  case "positive":
    let pair = try Oracle.values(tx, arg0: 20)
    let sum = try Oracle.add(
      tx, arg0: .existing(try pair.nested(0)), arg1: .existing(try pair.nested(1)))
    let generic = try Oracle.identity(tx, typeArguments: ["u64"], arg0: .existing(sum))
    try Oracle.check(tx, arg0: .existing(generic), arg1: .value(41))
    let boxes = try Oracle.boxes(tx)
    let first = try boxes.nested(0)
    let second = try boxes.nested(1)
    let changed = try Oracle.increment(tx, arg0: .existing(first), arg1: .existing(generic))
    try Oracle.check(tx, arg0: .existing(changed), arg1: .value(48))
    for _ in 0..<2 {
      try Oracle.check(
        tx, arg0: .existing(try Oracle.read(tx, arg0: .existing(first))), arg1: .value(48))
    }
    let vector = try tx.makeMoveVec(elementType: nil, values: [first, second])
    let total = try Oracle.sumBoxes(tx, arg0: .existing(vector))
    try Oracle.check(tx, arg0: .existing(total), arg1: .value(59))
    let ticket = try Oracle.ticket(tx, arg0: .existing(total))
    let redeemed = try Oracle.redeem(tx, arg0: .existing(ticket))
    try Oracle.check(tx, arg0: .existing(redeemed), arg1: .value(59))
    // Pure vector encoding at a ULEB128 boundary, including an empty inner vector.
    let nested: [[UInt64]] = [[], (0..<128).map(UInt64.init), [.max]]
    try Oracle.checkNested(tx, arg0: nested, arg1: nested)
    let nestedOptionType = ["0x1::option::Option<u64>"]
    try OptionModule.destroyNone(tx, typeArguments: nestedOptionType, arg0: nil)
    let someNone = try OptionModule.destroySome(
      tx, typeArguments: nestedOptionType, arg0: .option(nil))
    try OptionModule.destroyNone(tx, typeArguments: ["u64"], arg0: .existing(someNone))
    let someSome = try OptionModule.destroySome(
      tx, typeArguments: nestedOptionType, arg0: .option(.u64(7)))
    let seven = try OptionModule.destroySome(tx, typeArguments: ["u64"], arg0: .existing(someSome))
    try Oracle.check(tx, arg0: .existing(seven), arg1: .value(7))
    try Oracle.emitVerified(tx, arg0: .value(oracleNonce), arg1: .existing(redeemed))
  case "encodings":
    let values: [(String, MoveValue)] = [
      ("bool", .bool(true)),
      ("u8", .u8(.max)),
      ("u16", .u16(.max)),
      ("u32", .u32(.max)),
      ("u64", .u64(.max)),
      ("u128", .u128(Array(0..<16))),
      ("u256", .u256(Array(0..<32))),
      ("address", .address("0x42")),
      ("0x1::string::String", .string("Ω🙂\u{0}")),
      ("0x1::ascii::String", .string("\u{0}~")),
      ("vector<u8>", .vector((0..<128).map { .u8(UInt8($0)) })),
      ("vector<vector<u64>>", .vector([.vector([]), .vector([.u64(0), .u64(.max)])])),
    ]
    for (type, value) in values {
      try Oracle.identity(tx, typeArguments: [type], arg0: value)
    }
    try Oracle.emitVerified(tx, arg0: 2_026_093_002, arg1: 7)
  case "nested-index":
    let pair = try Oracle.values(tx, arg0: 1)
    try Oracle.check(tx, arg0: .existing(try pair.nested(2)), arg1: .value(1))
  case "ambiguous-result":
    try Oracle.check(tx, arg0: .existing(try Oracle.values(tx, arg0: 1)), arg1: .value(1))
  case "use-after-move":
    let box = try Oracle.newBox(tx, arg0: 7)
    try Oracle.consume(tx, arg0: .existing(box))
    try Oracle.read(tx, arg0: .existing(box))
  case "unused-ticket":
    try Oracle.ticket(tx, arg0: 1)
  case "forward-reference":
    try Oracle.check(tx, arg0: .existing(.result(1)), arg1: .value(1))
  case "wrong-type":
    try Oracle.check(tx, arg0: .existing(try Oracle.newBox(tx, arg0: 1)), arg1: .value(1))
  case "assertion":
    try Oracle.check(tx, arg0: 1, arg1: 2)
  case "overflow":
    try Oracle.add(tx, arg0: .max, arg1: 1)
  default:
    XCTFail("Unknown scenario \(scenario)")
  }
  return tx
}

final class OracleTests: XCTestCase {
  func testEveryOracleScenarioMatchesTheGeneratedKotlinBytes() throws {
    for scenario in oracleScenarios {
      let bytes = try oracleTransaction(scenario).transactionKindBytes()
      XCTAssertEqual(
        Data(bytes).base64EncodedString(), try reference("oracle-\(scenario)"), scenario)
    }
  }
}
