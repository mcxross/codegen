import SuiKit
import XCTest

@testable import CodegenSuiRuntime
// SuiKit's GraphQL types share these names.
import enum CodegenSuiRuntime.MoveType
import enum CodegenSuiRuntime.MoveValue

/// Mirrors runtime-sui's SuiRuntimeEncodingTest and SuiConformanceEncodingTest: the expected bytes
/// follow the BCS layout directly, independently of the encoder.
final class PureEncodingTests: XCTestCase {
  private let addressOne = [UInt8](repeating: 0, count: 31) + [1]

  func testFixedWidthValuesMatchSuiPureArgumentLayout() throws {
    let id = MoveType.datatype(address: "0x2", module: "object", name: "ID")
    let optionId = option(id)
    let address42 = [UInt8](repeating: 0, count: 31) + [0x42]
    XCTAssertEqual(try pure(id, .address("0x42")), address42)
    XCTAssertEqual(try pure(optionId, .option(.address("0x42"))), [1] + address42)
    XCTAssertEqual(try pure(optionId, .option(nil)), [0])
    XCTAssertEqual(try pure(.u128, .u128(Array(0..<16))), Array(0..<16))
    XCTAssertEqual(try pure(.u256, .u256(Array(0..<32))), Array(0..<32))
    XCTAssertEqual(
      try pure(.indexedTypeParameter(0), .u64(42), typeArguments: ["u64"]),
      [42] + [UInt8](repeating: 0, count: 7))
    XCTAssertEqual(
      try pure(
        .vector(.indexedTypeParameter(0)), .vector([.u64(1), .u64(2)]), typeArguments: ["u64"]),
      [2, 1] + [UInt8](repeating: 0, count: 7) + [2] + [UInt8](repeating: 0, count: 7))
  }

  func testUnsignedBoundariesHaveExactWidthsAndLittleEndianOrder() throws {
    XCTAssertEqual(try pure(.u8, .u8(.max)), [255])
    XCTAssertEqual(try pure(.u16, .u16(.max)), [255, 255])
    XCTAssertEqual(try pure(.u32, .u32(.max)), [UInt8](repeating: 255, count: 4))
    XCTAssertEqual(try pure(.u64, .u64(.max)), [UInt8](repeating: 255, count: 8))
    XCTAssertEqual(
      try pure(.u128, .u128([UInt8](repeating: 255, count: 16))),
      [UInt8](repeating: 255, count: 16))
    XCTAssertEqual(
      try pure(.u256, .u256([UInt8](repeating: 255, count: 32))),
      [UInt8](repeating: 255, count: 32))
    XCTAssertEqual(try pure(.u64, .u64(0x0102_0304_0506_0708)), [8, 7, 6, 5, 4, 3, 2, 1])
    XCTAssertEqual(try pure(.u64, .u64(0)), [UInt8](repeating: 0, count: 8))
    XCTAssertEqual(try pure(.bool, .bool(false)), [0])
    XCTAssertEqual(try pure(.bool, .bool(true)), [1])
  }

  func testVectorsCrossUleb128LengthBoundaries() throws {
    let prefixes: [Int: [UInt8]] = [
      0: [0], 1: [1], 127: [127], 128: [0x80, 1], 16383: [0xff, 0x7f], 16384: [0x80, 0x80, 1],
    ]
    for (length, prefix) in prefixes {
      let value = MoveValue.vector(Array(repeating: .u8(42), count: length))
      XCTAssertEqual(
        try pure(.vector(.u8), value), prefix + [UInt8](repeating: 42, count: length),
        "length \(length)")
    }
    XCTAssertEqual(
      try pure(.vector(.vector(.u8)), .vector([.vector([]), .vector([.u8(1), .u8(2)])])),
      [2, 0, 2, 1, 2])
  }

  func testOptionsPreserveEmptyValuesAndGenericSubstitution() throws {
    let type = option(.vector(.indexedTypeParameter(0)))
    XCTAssertEqual(try pure(type, .option(nil), typeArguments: ["u16"]), [0])
    XCTAssertEqual(try pure(type, .option(.vector([])), typeArguments: ["u16"]), [1, 0])
    XCTAssertEqual(
      try pure(type, .option(.vector([.u16(258)])), typeArguments: ["u16"]), [1, 1, 2, 1])
  }

  func testExplicitNestedOptionsHaveDistinctBytes() throws {
    let type = option(option(.u64))
    XCTAssertEqual(try pure(type, .option(nil)), [0])
    XCTAssertEqual(try pure(type, .option(.option(nil))), [1, 0])
    XCTAssertEqual(
      try pure(type, .option(.option(.u64(7)))), [1, 1, 7] + [UInt8](repeating: 0, count: 7))
    XCTAssertThrowsError(try pure(type, .u64(7)))
  }

  func testStringsUseUtf8BytesAndAsciiRejectsNonAscii() throws {
    let string = MoveType.datatype(address: "0x1", module: "string", name: "String")
    let ascii = MoveType.datatype(address: "0x1", module: "ascii", name: "String")
    XCTAssertEqual(try pure(string, .string("A😀")), [5, 0x41, 0xf0, 0x9f, 0x98, 0x80])
    XCTAssertEqual(try pure(string, .string("")), [0])
    XCTAssertEqual(try pure(ascii, .string("\u{7f}")), [1, 127])
    XCTAssertThrowsError(try pure(ascii, .string("é")))
  }

  func testAddressesAndIdsUseFixedBytesWithoutVectorPrefix() throws {
    XCTAssertEqual(try pure(.address, .address("0x1")), addressOne)
    XCTAssertEqual(
      try pure(.datatype(address: "0x2", module: "object", name: "ID"), .address("0x01")),
      addressOne)
  }

  func testExistingArgumentsAndContextOmissionPreserveCommandPositions() throws {
    let tx = SuiTransaction()
    let amount = tx.builder.pure(bytes: kotlinBytes([1, 0, 0, 0, 0, 0, 0, 0]))
    let prior = try XCTUnwrap(
      try tx.builder.splitCoins(coin: Argument.GasCoin.shared, into: [amount]).first)
    let function = descriptor([
      MoveParameterDescriptor(name: "value", type: .u64),
      MoveParameterDescriptor(
        name: "ctx", type: .datatype(address: "0x2", module: "tx_context", name: "TxContext"),
        source: .txContext),
    ])
    try tx.moveCall(packageId: "0x42", function: function, inputs: [.existing(SuiArgument(prior))])
    let call = try XCTUnwrap(try tx.build().commands[1] as? Command.MoveCall)
    XCTAssertEqual(call.moveCall.arguments, [prior])
  }

  func testInvalidWidthsTypeArityAndInputArityFailLocally() throws {
    for width in [0, 15, 17, 32] {
      XCTAssertThrowsError(try pure(.u128, .u128([UInt8](repeating: 0, count: width))))
    }
    for width in [0, 16, 31, 33] {
      XCTAssertThrowsError(try pure(.u256, .u256([UInt8](repeating: 0, count: width))))
    }
    XCTAssertThrowsError(try pure(.u128, .u64(1)))
    let tx = SuiTransaction()
    XCTAssertThrowsError(
      try tx.moveCall(packageId: "0x42", function: descriptor([]), inputs: [], typeArguments: ["u8"])
    ) { XCTAssertEqual($0 as? CodegenSuiError, .typeArgumentCount(function: "call", expected: 0, actual: 1)) }
    XCTAssertThrowsError(
      try tx.moveCall(packageId: "0x42", function: descriptor([]), inputs: [.value(.u64(1))])
    ) { XCTAssertEqual($0 as? CodegenSuiError, .unusedInputs(function: "call", expected: 0, actual: 1)) }
    XCTAssertThrowsError(
      try tx.moveCall(
        packageId: "0x42", function: descriptor([MoveParameterDescriptor(name: nil, type: .u64)]),
        inputs: [])
    ) { XCTAssertEqual($0 as? CodegenSuiError, .missingInput(function: "call", index: 0)) }
  }

  func testUidAndNonPureOptionsRequireExistingArguments() {
    let uid = MoveType.datatype(address: "0x2", module: "object", name: "UID")
    XCTAssertThrowsError(try pure(uid, .object("0x42")))
    let objectOption = option(.datatype(address: "0x42", module: "counter", name: "Counter"))
    XCTAssertThrowsError(try pure(objectOption, .option(.object("0x42"))))
  }

  func testTypeTagsParseNestedGenericsAndRejectMalformedInput() throws {
    XCTAssertEqual(
      try TypeTagParser.parse("0x2::coin::Coin<0x2::sui::SUI>"),
      .datatype(
        address: normalizedAddress("0x2"), module: "coin", name: "Coin",
        typeArguments: [
          MoveTypeArgument(
            phantom: false,
            argument: .datatype(address: normalizedAddress("0x2"), module: "sui", name: "SUI"))
        ]))
    XCTAssertEqual(try TypeTagParser.parse(" vector< vector<u8> > "), .vector(.vector(.u8)))
    XCTAssertThrowsError(try TypeTagParser.parse("vector<u8"))
    XCTAssertThrowsError(try TypeTagParser.parse("u64 u8"))
    XCTAssertThrowsError(try TypeTagParser.parse("0x2::coin"))
  }

  func testPureInputsAndCoinCommandsUseTheBuilder() throws {
    let tx = SuiTransaction()
    let amount = try tx.pure(.u64(1_000_000), type: "u64")
    let coins = try tx.splitCoins(.gasCoin, amounts: [amount])
    tx.transferObjects(coins, to: try tx.pure(.address("0x1"), type: "address"))
    let built = try tx.build()
    XCTAssertEqual(
      swiftBytes(try XCTUnwrap(built.inputs[0] as? CallArg.Pure).data),
      [64, 66, 15, 0, 0, 0, 0, 0])
    XCTAssertEqual(swiftBytes(try XCTUnwrap(built.inputs[1] as? CallArg.Pure).data), addressOne)
    XCTAssertEqual(coins.map(\.raw), [Argument.NestedResult(commandIndex: 0, returnValueIndex: 0)])
    XCTAssertTrue(built.commands[1] is Command.TransferObjects)
    XCTAssertThrowsError(try tx.pure(.u8(1), type: "u64"))
  }

  func testNestedResultsRequireACommandResult() throws {
    XCTAssertEqual(
      try SuiArgument.result(3).nested(1).raw,
      Argument.NestedResult(commandIndex: 3, returnValueIndex: 1))
    XCTAssertThrowsError(try SuiArgument.gasCoin.nested(0))
  }

  private func option(_ type: MoveType) -> MoveType {
    .datatype(
      address: "0x1", module: "option", name: "Option",
      typeArguments: [MoveTypeArgument(phantom: false, argument: type)])
  }

  private func descriptor(_ parameters: [MoveParameterDescriptor], generics: [String] = [])
    -> MoveFunctionDescriptor
  {
    MoveFunctionDescriptor(
      module: "test", name: "call", visibility: .public, entry: true, typeParameters: generics,
      parameters: parameters, returns: [])
  }

  private func pure(_ type: MoveType, _ value: MoveValue, typeArguments: [String] = []) throws
    -> [UInt8]
  {
    let tx = SuiTransaction()
    try tx.moveCall(
      packageId: "0x42",
      function: descriptor(
        [MoveParameterDescriptor(name: nil, type: type)],
        generics: typeArguments.indices.map { "T\($0)" }),
      inputs: [.value(value)], typeArguments: typeArguments)
    let input = try XCTUnwrap(try tx.build().inputs.first as? CallArg.Pure)
    return swiftBytes(input.data)
  }
}
