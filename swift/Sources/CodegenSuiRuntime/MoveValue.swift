public indirect enum MoveValue: Hashable, Sendable {
  case bool(Bool)
  case u8(UInt8)
  case u16(UInt16)
  case u32(UInt32)
  case u64(UInt64)
  /// Exactly 16 little-endian bytes.
  case u128([UInt8])
  /// Exactly 32 little-endian bytes.
  case u256([UInt8])
  /// An `address` or an `object::ID`.
  case address(String)
  /// A `string::String` or `ascii::String`.
  case string(String)
  case vector([MoveValue])
  /// A `option::Option`; `.option(nil)` is `none`.
  case option(MoveValue?)
  /// An object input, by object ID.
  case object(String)
}

public enum MoveInput<Value> {
  case value(Value)
  case existing(SuiArgument)

  public func map<T>(_ transform: (Value) throws -> T) rethrows -> MoveInput<T> {
    switch self {
    case .value(let value): return .value(try transform(value))
    case .existing(let argument): return .existing(argument)
    }
  }
}

/// Converts a value that cannot exist, such as a `UID`, which only an earlier command can supply.
public func unreachable(_ value: Never) -> MoveValue {}
