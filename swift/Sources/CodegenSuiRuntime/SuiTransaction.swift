import SuiKit

public struct SuiArgument {
  public let raw: Argument

  public init(_ raw: Argument) {
    self.raw = raw
  }

  public static var gasCoin: SuiArgument { SuiArgument(Argument.GasCoin.shared) }

  public static func input(_ index: UInt16) -> SuiArgument {
    SuiArgument(Argument.Input(index: index))
  }

  public static func result(_ command: UInt16) -> SuiArgument {
    SuiArgument(Argument.Result(commandResult: command))
  }

  public static func nestedResult(_ command: UInt16, _ index: UInt16) -> SuiArgument {
    SuiArgument(Argument.NestedResult(commandIndex: command, returnValueIndex: index))
  }

  /// One value of a command that returns several.
  public func nested(_ index: UInt16) throws -> SuiArgument {
    guard let result = raw as? Argument.Result else {
      throw CodegenSuiError.invalidArgument("nested(_:) requires a command result, got \(raw)")
    }
    return .nestedResult(result.commandResult, index)
  }
}

public final class SuiTransaction {
  public let builder: ProgrammableTransactionBuilder
  let dsl: PtbDsl

  public init(builder: ProgrammableTransactionBuilder = ProgrammableTransactionBuilder()) {
    self.builder = builder
    self.dsl = PtbDsl(builder: builder)
  }

  /// Finishes the transaction. Object inputs given by ID must be resolved first, as SuiKit requires.
  public func build() throws -> ProgrammableTransaction {
    try builder.build()
  }

  /// BCS bytes of the finished transaction as a `TransactionKind`, as `serialized-tx-kind` expects.
  public func transactionKindBytes() throws -> [UInt8] {
    swiftBytes(try build().toTransactionKindBcs())
  }

  /// Adds a pure input encoded as the Move type `type`, such as `u64` or `address`.
  public func pure(_ value: MoveValue, type: String) throws -> SuiArgument {
    var bytes: [UInt8] = []
    try PureEncoder.encode(value, as: TypeTagParser.parse(type), into: &bytes)
    return SuiArgument(builder.pure(bytes: kotlinBytes(bytes)))
  }

  public func splitCoins(_ coin: SuiArgument, amounts: [SuiArgument]) throws -> [SuiArgument] {
    try builder.splitCoins(coin: coin.raw, into: amounts.map(\.raw)).map(SuiArgument.init)
  }

  @discardableResult
  public func transferObjects(_ objects: [SuiArgument], to recipient: SuiArgument) -> SuiArgument {
    SuiArgument(builder.transferObjects(objects: objects.map(\.raw), address: recipient.raw))
  }

  /// Adds a `MakeMoveVec` command. `elementType` is a Move type such as `u64`; `nil` builds an
  /// object vector whose type comes from its first element.
  @discardableResult
  public func makeMoveVec(elementType: String?, values: [SuiArgument]) throws -> SuiArgument {
    let typeTag = try elementType.map { try suiTypeTag(TypeTagParser.parse($0)) }
    return SuiArgument(builder.makeMoveVec(typeTag: typeTag, values: values.map(\.raw)))
  }
}

func kotlinBytes(_ bytes: [UInt8]) -> KotlinByteArray {
  let array = KotlinByteArray(size: Int32(bytes.count))
  for (index, byte) in bytes.enumerated() {
    array.set(index: Int32(index), value: Int8(bitPattern: byte))
  }
  return array
}

func swiftBytes(_ bytes: KotlinByteArray) -> [UInt8] {
  (0..<bytes.size).map { UInt8(bitPattern: bytes.get(index: $0)) }
}
