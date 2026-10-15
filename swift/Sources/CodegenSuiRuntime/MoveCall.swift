import SuiKit

extension SuiTransaction {
  /// Adds a call to `function`. Each value input is encoded as the parameter type it is passed for,
  /// and clock, random, deny-list and system parameters are supplied automatically.
  @discardableResult
  public func moveCall(
    packageId: String, function: MoveFunctionDescriptor, inputs: [MoveInput<MoveValue>],
    typeArguments: [String] = []
  ) throws -> SuiArgument {
    guard typeArguments.count == function.typeParameters.count else {
      throw CodegenSuiError.typeArgumentCount(
        function: function.name, expected: function.typeParameters.count,
        actual: typeArguments.count)
    }
    let resolvedTypes = try typeArguments.map(TypeTagParser.parse)
    let typeTags = try resolvedTypes.map(suiTypeTag)
    let namedTypes = Dictionary(
      zip(function.typeParameters, resolvedTypes), uniquingKeysWith: { _, last in last })

    var arguments: [Argument] = []
    var inputIndex = 0
    for parameter in function.parameters {
      switch parameter.source {
      case .user:
        guard inputIndex < inputs.count else {
          throw CodegenSuiError.missingInput(function: function.name, index: inputIndex)
        }
        switch inputs[inputIndex] {
        case .existing(let argument):
          arguments.append(argument.raw)
        case .value(let value):
          let type = try resolve(parameter.type, named: namedTypes, indexed: resolvedTypes)
          arguments.append(try encode(value, as: type))
        }
        inputIndex += 1
      case .txContext: break
      case .clock: arguments.append(dsl.clock())
      case .system: arguments.append(dsl.system())
      case .random: arguments.append(dsl.random())
      case .denyList: arguments.append(dsl.denyList())
      }
    }
    guard inputIndex == inputs.count else {
      throw CodegenSuiError.unusedInputs(
        function: function.name, expected: inputIndex, actual: inputs.count)
    }
    let result = try builder.moveCall(
      target: "\(packageId)::\(function.module)::\(function.name)", typeArgs: typeTags,
      args: arguments)
    return SuiArgument(result)
  }

  private func encode(_ value: MoveValue, as type: MoveType) throws -> Argument {
    if isPure(type) {
      var bytes: [UInt8] = []
      try PureEncoder.encode(value, as: type, into: &bytes)
      return builder.pure(bytes: kotlinBytes(bytes))
    }
    switch type {
    case .reference(_, let inner):
      return try encode(value, as: inner)
    case .vector(let element):
      guard case .vector(let items) = value else {
        throw CodegenSuiError.invalidValue("Expected a vector for \(type), got \(value)")
      }
      let values = try items.map { try encode($0, as: element) }
      return builder.makeMoveVec(typeTag: try suiTypeTag(element), values: values)
    case .datatype:
      if isObjectUid(type) {
        throw CodegenSuiError.invalidValue(
          "UID cannot be supplied as an object ID; pass a transaction result with MoveInput.existing")
      }
      if isMoveOption(type) {
        throw CodegenSuiError.invalidValue(
          "Option of a non-pure type requires a transaction result with MoveInput.existing")
      }
      guard case .object(let id) = value else {
        throw CodegenSuiError.invalidValue("Expected an object ID for \(type), got \(value)")
      }
      return builder.object(id: id)
    default:
      throw CodegenSuiError.invalidValue("Cannot encode non-pure value for \(type)")
    }
  }
}

private func resolve(_ type: MoveType, named: [String: MoveType], indexed: [MoveType]) throws
  -> MoveType
{
  switch type {
  case .namedTypeParameter(let name):
    guard let resolved = named[name] else {
      throw CodegenSuiError.invalidTypeTag("Unknown type parameter \(name)")
    }
    return resolved
  case .indexedTypeParameter(let index):
    guard indexed.indices.contains(index) else {
      throw CodegenSuiError.invalidTypeTag("Unknown type parameter index \(index)")
    }
    return indexed[index]
  case .reference(let mutable, let inner):
    return .reference(mutable: mutable, try resolve(inner, named: named, indexed: indexed))
  case .vector(let element):
    return .vector(try resolve(element, named: named, indexed: indexed))
  case .datatype(let address, let module, let name, let typeArguments):
    return .datatype(
      address: address, module: module, name: name,
      typeArguments: try typeArguments.map {
        MoveTypeArgument(
          phantom: $0.phantom, argument: try resolve($0.argument, named: named, indexed: indexed))
      })
  default:
    return type
  }
}

private func isPure(_ type: MoveType) -> Bool {
  switch type {
  case .bool, .u8, .u16, .u32, .u64, .u128, .u256, .address, .signer: return true
  case .placeholder, .indexedTypeParameter, .namedTypeParameter: return false
  case .reference(_, let inner): return isPure(inner)
  case .vector(let element): return isPure(element)
  case .datatype(let address, let module, let name, let typeArguments):
    let normalized = normalizedAddress(address)
    if normalized == moveStdlibAddress {
      if (module == "ascii" || module == "string") && name == "String" { return true }
      if isMoveOption(type) {
        return typeArguments.count == 1 && isPure(typeArguments[0].argument)
      }
    }
    return normalized == suiFrameworkAddress && module == "object" && name == "ID"
  }
}

private func isMoveOption(_ type: MoveType) -> Bool {
  guard case .datatype(let address, let module, let name, _) = type else { return false }
  return normalizedAddress(address) == moveStdlibAddress && module == "option" && name == "Option"
}

private func isObjectUid(_ type: MoveType) -> Bool {
  guard case .datatype(let address, let module, let name, _) = type else { return false }
  return normalizedAddress(address) == suiFrameworkAddress && module == "object" && name == "UID"
}

enum PureEncoder {
  static func encode(_ value: MoveValue, as type: MoveType, into out: inout [UInt8]) throws {
    switch (type, value) {
    case (.bool, .bool(let flag)): out.append(flag ? 1 : 0)
    case (.u8, .u8(let number)): out.append(number)
    case (.u16, .u16(let number)): littleEndian(number, into: &out)
    case (.u32, .u32(let number)): littleEndian(number, into: &out)
    case (.u64, .u64(let number)): littleEndian(number, into: &out)
    case (.u128, .u128(let bytes)): try fixedWidth(bytes, 16, "u128", into: &out)
    case (.u256, .u256(let bytes)): try fixedWidth(bytes, 32, "u256", into: &out)
    case (.address, .address(let address)): out += try addressBytes(address)
    case (.signer, _):
      throw CodegenSuiError.invalidValue("signer is not a valid pure argument")
    case (.placeholder, _):
      throw CodegenSuiError.invalidValue(
        "Placeholder Move type cannot be encoded as a pure argument")
    case (.reference(_, let inner), _):
      try encode(value, as: inner, into: &out)
    case (.vector(let element), .vector(let items)):
      uleb128(items.count, into: &out)
      for item in items { try encode(item, as: element, into: &out) }
    case (.datatype(let address, let module, let name, let typeArguments), _):
      try encodeDatatype(
        value, address: normalizedAddress(address), module: module, name: name,
        typeArguments: typeArguments, into: &out)
    case (.indexedTypeParameter, _), (.namedTypeParameter, _):
      throw CodegenSuiError.invalidValue("Type parameters must be resolved before encoding")
    default:
      throw CodegenSuiError.invalidValue("Expected a value of type \(type), got \(value)")
    }
  }

  private static func encodeDatatype(
    _ value: MoveValue, address: String, module: String, name: String,
    typeArguments: [MoveTypeArgument], into out: inout [UInt8]
  ) throws {
    if address == moveStdlibAddress && (module == "ascii" || module == "string") && name == "String"
    {
      guard case .string(let text) = value else {
        throw CodegenSuiError.invalidValue("Expected a string for \(module)::String, got \(value)")
      }
      if module == "ascii" && !text.unicodeScalars.allSatisfy({ $0.value <= 0x7f }) {
        throw CodegenSuiError.invalidValue("ascii::String requires ASCII text")
      }
      let utf8 = Array(text.utf8)
      uleb128(utf8.count, into: &out)
      out += utf8
    } else if address == moveStdlibAddress && module == "option" && name == "Option" {
      guard typeArguments.count == 1 else {
        throw CodegenSuiError.invalidValue("Option requires one type argument")
      }
      guard case .option(let inner) = value else {
        throw CodegenSuiError.invalidValue("Expected an option, got \(value)")
      }
      if let inner {
        uleb128(1, into: &out)
        try encode(inner, as: typeArguments[0].argument, into: &out)
      } else {
        uleb128(0, into: &out)
      }
    } else if address == suiFrameworkAddress && module == "object" && name == "ID" {
      guard case .address(let id) = value else {
        throw CodegenSuiError.invalidValue("Expected an object ID address, got \(value)")
      }
      out += try addressBytes(id)
    } else {
      throw CodegenSuiError.invalidValue("Unsupported pure datatype \(address)::\(module)::\(name)")
    }
  }

  private static func fixedWidth(
    _ bytes: [UInt8], _ width: Int, _ name: String, into out: inout [UInt8]
  ) throws {
    guard bytes.count == width else {
      throw CodegenSuiError.invalidValue("\(name) requires exactly \(width) little-endian bytes")
    }
    out += bytes
  }

  private static func littleEndian<T: FixedWidthInteger>(_ value: T, into out: inout [UInt8]) {
    withUnsafeBytes(of: value.littleEndian) { out.append(contentsOf: $0) }
  }

  static func uleb128(_ value: Int, into out: inout [UInt8]) {
    var remaining = UInt64(value)
    repeat {
      var byte = UInt8(remaining & 0x7f)
      remaining >>= 7
      if remaining != 0 { byte |= 0x80 }
      out.append(byte)
    } while remaining != 0
  }
}
