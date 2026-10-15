public enum MoveVisibility: Hashable, Sendable {
  case `public`
  case friend
  case `package`
  case `private`
}

/// Where a call argument comes from; only `user` parameters take an input.
public enum MoveParameterSource: Hashable, Sendable {
  case user
  case txContext
  case clock
  case system
  case random
  case denyList
}

public struct MoveFieldDescriptor: Hashable, Sendable {
  public let name: String
  public let type: MoveType
  public let doc: String?

  public init(name: String, type: MoveType, doc: String? = nil) {
    self.name = name
    self.type = type
    self.doc = doc
  }
}

public struct MoveStructDescriptor: Hashable, Sendable {
  public let address: String
  public let module: String
  public let name: String
  public let typeParameters: [String]
  public let fields: [MoveFieldDescriptor]
  public let doc: String?

  public init(
    address: String, module: String, name: String, typeParameters: [String] = [],
    fields: [MoveFieldDescriptor], doc: String? = nil
  ) {
    self.address = address
    self.module = module
    self.name = name
    self.typeParameters = typeParameters
    self.fields = fields
    self.doc = doc
  }

  public var type: MoveType { .datatype(address: address, module: module, name: name) }
}

public struct MoveVariantDescriptor: Hashable, Sendable {
  public let name: String
  public let fields: [MoveFieldDescriptor]
  public let doc: String?

  public init(name: String, fields: [MoveFieldDescriptor], doc: String? = nil) {
    self.name = name
    self.fields = fields
    self.doc = doc
  }
}

public struct MoveEnumDescriptor: Hashable, Sendable {
  public let address: String
  public let module: String
  public let name: String
  public let typeParameters: [String]
  public let variants: [MoveVariantDescriptor]
  public let doc: String?

  public init(
    address: String, module: String, name: String, typeParameters: [String] = [],
    variants: [MoveVariantDescriptor], doc: String? = nil
  ) {
    self.address = address
    self.module = module
    self.name = name
    self.typeParameters = typeParameters
    self.variants = variants
    self.doc = doc
  }

  public var type: MoveType { .datatype(address: address, module: module, name: name) }
}

public struct MoveParameterDescriptor: Hashable, Sendable {
  public let name: String?
  public let type: MoveType
  public let source: MoveParameterSource

  public init(name: String?, type: MoveType, source: MoveParameterSource = .user) {
    self.name = name
    self.type = type
    self.source = source
  }
}

public struct MoveFunctionDescriptor: Hashable, Sendable {
  public let module: String
  public let name: String
  public let visibility: MoveVisibility
  public let entry: Bool
  public let typeParameters: [String]
  public let parameters: [MoveParameterDescriptor]
  public let returns: [MoveType]
  public let doc: String?

  public init(
    module: String, name: String, visibility: MoveVisibility, entry: Bool,
    typeParameters: [String], parameters: [MoveParameterDescriptor], returns: [MoveType],
    doc: String? = nil
  ) {
    self.module = module
    self.name = name
    self.visibility = visibility
    self.entry = entry
    self.typeParameters = typeParameters
    self.parameters = parameters
    self.returns = returns
    self.doc = doc
  }
}
