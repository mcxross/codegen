import SuiKit

let moveStdlibAddress = normalizedAddress("0x1")
let suiFrameworkAddress = normalizedAddress("0x2")

func normalizedAddress(_ value: String) -> String {
  let hex = value.hasPrefix("0x") ? String(value.dropFirst(2)) : value
  return "0x" + String(repeating: "0", count: max(0, 64 - hex.count)) + hex.lowercased()
}

func addressBytes(_ value: String) throws -> [UInt8] {
  do {
    return swiftBytes(try AccountAddress.companion.fromString(s: value).data)
  } catch {
    throw CodegenSuiError.invalidValue("Invalid address \(value): \(error.localizedDescription)")
  }
}

enum TypeTagParser {
  static func parse(_ source: String) throws -> MoveType {
    var parser = Parser(source)
    let parsed = try parser.parseType()
    parser.skipWhitespace()
    guard parser.atEnd else {
      throw CodegenSuiError.invalidTypeTag("Unexpected trailing characters in type tag: \(source)")
    }
    return parsed
  }

  private struct Parser {
    let source: String
    private let characters: [Character]
    private var index = 0

    init(_ source: String) {
      self.source = source
      characters = Array(source)
    }

    var atEnd: Bool { index == characters.count }

    mutating func parseType() throws -> MoveType {
      skipWhitespace()
      if tryConsume("vector") {
        try consume("<")
        let inner = try parseType()
        try consume(">")
        return .vector(inner)
      }
      let identifier = try parseIdentifier()
      switch identifier {
      case "bool": return .bool
      case "u8": return .u8
      case "u16": return .u16
      case "u32": return .u32
      case "u64": return .u64
      case "u128": return .u128
      case "u256": return .u256
      case "address": return .address
      case "signer": return .signer
      default:
        try consume(":")
        try consume(":")
        let module = try parseIdentifier()
        try consume(":")
        try consume(":")
        let name = try parseIdentifier()
        var typeArguments: [MoveTypeArgument] = []
        if peek() == "<" {
          try consume("<")
          while true {
            typeArguments.append(MoveTypeArgument(phantom: false, argument: try parseType()))
            skipWhitespace()
            if peek() == "," {
              try consume(",")
              continue
            }
            break
          }
          try consume(">")
        }
        _ = try addressBytes(identifier)
        return .datatype(
          address: normalizedAddress(identifier), module: module, name: name,
          typeArguments: typeArguments)
      }
    }

    private mutating func parseIdentifier() throws -> String {
      skipWhitespace()
      let start = index
      while index < characters.count,
        characters[index].isLetter || characters[index].isNumber || characters[index] == "_"
      {
        index += 1
      }
      guard start != index else {
        throw CodegenSuiError.invalidTypeTag("Expected identifier in type tag: \(source)")
      }
      return String(characters[start..<index])
    }

    private mutating func tryConsume(_ word: String) -> Bool {
      skipWhitespace()
      let candidate = Array(word)
      guard index + candidate.count <= characters.count,
        Array(characters[index..<index + candidate.count]) == candidate
      else { return false }
      index += candidate.count
      return true
    }

    private mutating func consume(_ expected: Character) throws {
      skipWhitespace()
      guard peek() == expected else {
        throw CodegenSuiError.invalidTypeTag("Expected '\(expected)' in type tag: \(source)")
      }
      index += 1
    }

    private func peek() -> Character? { index < characters.count ? characters[index] : nil }

    mutating func skipWhitespace() {
      while index < characters.count, characters[index].isWhitespace { index += 1 }
    }
  }
}

func suiTypeTag(_ type: MoveType) throws -> TypeTag {
  switch type {
  case .bool: return TypeTag.Bool.shared
  case .u8: return TypeTag.U8.shared
  case .u16: return TypeTag.U16.shared
  case .u32: return TypeTag.U32.shared
  case .u64: return TypeTag.U64.shared
  case .u128: return TypeTag.U128.shared
  case .u256: return TypeTag.U256.shared
  case .address: return TypeTag.Address.shared
  case .signer: return TypeTag.Signer.shared
  case .placeholder:
    throw CodegenSuiError.invalidTypeTag("Placeholder Move type cannot be converted to a TypeTag")
  case .reference(_, let inner): return try suiTypeTag(inner)
  case .vector(let element): return TypeTag.Vector(elementType: try suiTypeTag(element))
  case .datatype(let address, let module, let name, let typeArguments):
    let structTag = StructTag(
      address: try AccountAddress.companion.fromString(s: address), module: module, name: name,
      typeParams: try typeArguments.map { try suiTypeTag($0.argument) })
    return TypeTag.Struct(tag: structTag)
  case .indexedTypeParameter, .namedTypeParameter:
    throw CodegenSuiError.invalidTypeTag("Type parameters must be resolved before creating TypeTag")
  }
}
