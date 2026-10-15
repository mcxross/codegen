public enum CodegenSuiError: Error, CustomStringConvertible, Equatable {
  case typeArgumentCount(function: String, expected: Int, actual: Int)
  case missingInput(function: String, index: Int)
  case unusedInputs(function: String, expected: Int, actual: Int)
  case invalidValue(String)
  case invalidTypeTag(String)
  case invalidArgument(String)

  public var description: String {
    switch self {
    case .typeArgumentCount(let function, let expected, let actual):
      return "Expected \(expected) type arguments for \(function), got \(actual)"
    case .missingInput(let function, let index):
      return "Missing input \(index) for \(function)"
    case .unusedInputs(let function, let expected, let actual):
      return "Unused inputs for \(function): expected \(expected) but received \(actual)"
    case .invalidValue(let message), .invalidTypeTag(let message), .invalidArgument(let message):
      return message
    }
  }
}
