public indirect enum MoveType: Hashable, Sendable {
  case bool
  case u8
  case u16
  case u32
  case u64
  case u128
  case u256
  case address
  case signer
  case placeholder
  case datatype(address: String, module: String, name: String, typeArguments: [MoveTypeArgument] = [])
  case vector(MoveType)
  case reference(mutable: Bool, MoveType)
  case indexedTypeParameter(Int)
  case namedTypeParameter(String)
}

public struct MoveTypeArgument: Hashable, Sendable {
  public let phantom: Bool
  public let argument: MoveType

  public init(phantom: Bool, argument: MoveType) {
    self.phantom = phantom
    self.argument = argument
  }
}
