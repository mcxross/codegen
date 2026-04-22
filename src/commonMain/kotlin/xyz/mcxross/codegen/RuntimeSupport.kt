package xyz.mcxross.codegen

object RuntimeSupport {
  fun render(runtimePackage: String): String =
    """
    package $runtimePackage

    import xyz.mcxross.bcs.Bcs
    import xyz.mcxross.bcs.stream.BcsDataOutputBuffer
    import xyz.mcxross.ksui.core.model.AccountAddress
    import xyz.mcxross.ksui.core.model.StructTag
    import xyz.mcxross.ksui.core.model.TypeTag
    import xyz.mcxross.ksui.core.ptb.Argument
    import xyz.mcxross.ksui.core.ptb.PtbDsl
    import xyz.mcxross.ksui.core.ptb.ProgrammableTransactionBuilder

    public sealed interface MoveInput<out T> {
      public data class Value<T>(public val value: T) : MoveInput<T>

      public data class Existing(public val argument: Argument) : MoveInput<Nothing>
    }

    public fun <T> input(value: T): MoveInput<T> = MoveInput.Value(value)

    public fun existing(argument: Argument): MoveInput<Nothing> = MoveInput.Existing(argument)

    public enum class MoveVisibility {
      PUBLIC,
      FRIEND,
      PACKAGE,
      PRIVATE,
    }

    public enum class MoveParameterSource {
      USER,
      TX_CONTEXT,
      CLOCK,
      SYSTEM,
      RANDOM,
      DENY_LIST,
    }

    public data class MoveTypeArgument(
      public val phantom: Boolean,
      public val argument: MoveType,
    )

    public sealed interface MoveType {
      public data object Bool : MoveType

      public data object U8 : MoveType

      public data object U16 : MoveType

      public data object U32 : MoveType

      public data object U64 : MoveType

      public data object U128 : MoveType

      public data object U256 : MoveType

      public data object Address : MoveType

      public data object Signer : MoveType

      public data object Placeholder : MoveType

      public data class Datatype(
        public val address: String,
        public val module: String,
        public val name: String,
        public val typeArguments: List<MoveTypeArgument> = emptyList(),
      ) : MoveType

      public data class Vector(public val elementType: MoveType) : MoveType

      public data class Reference(public val mutable: Boolean, public val inner: MoveType) : MoveType

      public data class IndexedTypeParameter(public val index: Int) : MoveType

      public data class NamedTypeParameter(public val name: String) : MoveType
    }

    public data class MoveFieldDescriptor(
      public val name: String,
      public val type: MoveType,
      public val doc: String? = null,
    )

    public data class MoveStructDescriptor(
      public val address: String,
      public val module: String,
      public val name: String,
      public val typeParameters: List<String> = emptyList(),
      public val fields: List<MoveFieldDescriptor>,
      public val doc: String? = null,
    ) {
      public val type: MoveType.Datatype = MoveType.Datatype(address, module, name)
    }

    public data class MoveVariantDescriptor(
      public val name: String,
      public val fields: List<MoveFieldDescriptor>,
      public val doc: String? = null,
    )

    public data class MoveEnumDescriptor(
      public val address: String,
      public val module: String,
      public val name: String,
      public val typeParameters: List<String> = emptyList(),
      public val variants: List<MoveVariantDescriptor>,
      public val doc: String? = null,
    ) {
      public val type: MoveType.Datatype = MoveType.Datatype(address, module, name)
    }

    public data class MoveParameterDescriptor(
      public val name: String?,
      public val type: MoveType,
      public val source: MoveParameterSource = MoveParameterSource.USER,
    )

    public data class MoveFunctionDescriptor(
      public val module: String,
      public val name: String,
      public val visibility: MoveVisibility,
      public val entry: Boolean,
      public val typeParameters: List<String>,
      public val parameters: List<MoveParameterDescriptor>,
      public val returns: List<MoveType>,
      public val doc: String? = null,
    )

    private const val MOVE_STDLIB = "0x0000000000000000000000000000000000000000000000000000000000000001"
    private const val SUI_FRAMEWORK = "0x0000000000000000000000000000000000000000000000000000000000000002"
    private const val SUI_SYSTEM = "0x0000000000000000000000000000000000000000000000000000000000000003"

    public fun buildMoveCall(
      dsl: PtbDsl,
      packageId: String,
      function: MoveFunctionDescriptor,
      inputs: List<MoveInput<*>>,
      typeArgumentStrings: List<String> = emptyList(),
    ): Argument.Result {
      require(typeArgumentStrings.size == function.typeParameters.size) {
        "Expected ${'$'}{function.typeParameters.size} type arguments for ${'$'}{function.name}, got ${'$'}{typeArgumentStrings.size}"
      }

      val resolvedTypeArguments =
        typeArgumentStrings.map { parseMoveTypeTag(it) }.toList()
      val namedTypeArguments =
        function.typeParameters.withIndex().associate { indexed ->
          indexed.value to MoveTypeResolver.resolveNamed(function, indexed.index, resolvedTypeArguments)
        }

      val arguments = ArrayList<Argument>(function.parameters.size)
      var inputIndex = 0

      function.parameters.forEach { parameter ->
        when (parameter.source) {
          MoveParameterSource.USER -> {
            val input =
              inputs.getOrNull(inputIndex)
                ?: error("Missing input ${'$'}inputIndex for ${'$'}{function.name}")
            arguments += encodeInput(dsl.builder, parameter.type, input, namedTypeArguments)
            inputIndex += 1
          }

          MoveParameterSource.TX_CONTEXT -> Unit
          MoveParameterSource.CLOCK -> arguments += dsl.clock()
          MoveParameterSource.SYSTEM -> arguments += dsl.system()
          MoveParameterSource.RANDOM -> arguments += dsl.random()
          MoveParameterSource.DENY_LIST -> arguments += dsl.denyList()
        }
      }

      require(inputIndex == inputs.size) {
        "Unused inputs for ${'$'}{function.name}: expected ${'$'}inputIndex but received ${'$'}{inputs.size}"
      }

      return dsl.builder.moveCall(
        target = "${'$'}packageId::${'$'}{function.module}::${'$'}{function.name}",
        typeArgs = resolvedTypeArguments,
        args = arguments,
      )
    }

    private object MoveTypeResolver {
      fun resolveNamed(
        function: MoveFunctionDescriptor,
        index: Int,
        typeArguments: List<TypeTag>,
      ): MoveType {
        val typeName = function.typeParameters[index]
        return when (val tag = typeArguments[index]) {
          is TypeTag.Bool -> MoveType.Bool
          is TypeTag.U8 -> MoveType.U8
          is TypeTag.U16 -> MoveType.U16
          is TypeTag.U32 -> MoveType.U32
          is TypeTag.U64 -> MoveType.U64
          is TypeTag.U128 -> MoveType.U128
          is TypeTag.U256 -> MoveType.U256
          is TypeTag.Address -> MoveType.Address
          is TypeTag.Signer -> MoveType.Signer
          is TypeTag.Vector -> MoveType.Vector(resolve(tag.elementType))
          is TypeTag.Struct ->
            MoveType.Datatype(
              address = tag.tag.address.toString(),
              module = tag.tag.module,
              name = tag.tag.name,
              typeArguments =
                tag.tag.typeParams.map {
                  MoveTypeArgument(phantom = false, argument = resolve(it))
                },
            )
        }
      }

      fun resolve(typeTag: TypeTag): MoveType =
        when (typeTag) {
          is TypeTag.Bool -> MoveType.Bool
          is TypeTag.U8 -> MoveType.U8
          is TypeTag.U16 -> MoveType.U16
          is TypeTag.U32 -> MoveType.U32
          is TypeTag.U64 -> MoveType.U64
          is TypeTag.U128 -> MoveType.U128
          is TypeTag.U256 -> MoveType.U256
          is TypeTag.Address -> MoveType.Address
          is TypeTag.Signer -> MoveType.Signer
          is TypeTag.Vector -> MoveType.Vector(resolve(typeTag.elementType))
          is TypeTag.Struct ->
            MoveType.Datatype(
              address = typeTag.tag.address.toString(),
              module = typeTag.tag.module,
              name = typeTag.tag.name,
              typeArguments =
                typeTag.tag.typeParams.map {
                  MoveTypeArgument(phantom = false, argument = resolve(it))
                },
            )
        }
    }

    private fun encodeInput(
      builder: ProgrammableTransactionBuilder,
      type: MoveType,
      input: MoveInput<*>,
      namedTypeArguments: Map<String, MoveType>,
    ): Argument =
      when (input) {
        is MoveInput.Existing -> input.argument
        is MoveInput.Value -> encodeValue(builder, resolveType(type, namedTypeArguments), input.value)
      }

    private fun resolveType(type: MoveType, namedTypeArguments: Map<String, MoveType>): MoveType =
      when (type) {
        is MoveType.NamedTypeParameter -> namedTypeArguments[type.name] ?: error("Unknown type parameter ${'$'}{type.name}")
        is MoveType.Reference -> MoveType.Reference(type.mutable, resolveType(type.inner, namedTypeArguments))
        is MoveType.Vector -> MoveType.Vector(resolveType(type.elementType, namedTypeArguments))
        is MoveType.Datatype ->
          MoveType.Datatype(
            address = type.address,
            module = type.module,
            name = type.name,
            typeArguments =
              type.typeArguments.map { argument ->
                argument.copy(argument = resolveType(argument.argument, namedTypeArguments))
              },
          )

        else -> type
      }

    private fun encodeValue(builder: ProgrammableTransactionBuilder, type: MoveType, value: Any?): Argument {
      if (isPure(type)) {
        return builder.pure(encodePure(type, value))
      }

      return when (type) {
        is MoveType.Reference -> encodeValue(builder, type.inner, value)
        is MoveType.Vector -> {
          require(value is List<*>) { "Expected List for ${'$'}type, got ${'$'}value" }
          val values = value.map { element -> encodeValue(builder, type.elementType, element) }
          builder.makeMoveVec(toTypeTag(type.elementType), values)
        }

        is MoveType.Datatype -> {
          require(value is String) { "Expected object id string for ${'$'}type, got ${'$'}value" }
          builder.`object`(value)
        }

        else -> error("Cannot encode non-pure value for ${'$'}type")
      }
    }

    private fun isPure(type: MoveType): Boolean =
      when (type) {
        MoveType.Bool,
        MoveType.U8,
        MoveType.U16,
        MoveType.U32,
        MoveType.U64,
        MoveType.U128,
        MoveType.U256,
        MoveType.Address,
        MoveType.Signer -> true

        MoveType.Placeholder -> false

        is MoveType.Reference -> isPure(type.inner)
        is MoveType.Vector -> isPure(type.elementType)
        is MoveType.Datatype -> isPureDatatype(type)
        is MoveType.IndexedTypeParameter,
        is MoveType.NamedTypeParameter -> false
      }

    private fun isPureDatatype(type: MoveType.Datatype): Boolean {
      val address = canonicalAddress(type.address)
      if (address == MOVE_STDLIB) {
        if ((type.module == "ascii" || type.module == "string") && type.name == "String") return true
        if (type.module == "option" && type.name == "Option") return true
      }

      if (address == SUI_FRAMEWORK && type.module == "object" && (type.name == "ID" || type.name == "UID")) {
        return true
      }

      return false
    }

    @OptIn(ExperimentalUnsignedTypes::class)
    private fun encodePure(type: MoveType, value: Any?): ByteArray {
      val bcs = Bcs {}
      val output = BcsDataOutputBuffer()

      when (type) {
        MoveType.Bool -> output.addAll(bcs.encodeToByteArray(value as Boolean))
        MoveType.U8 -> output.addAll(bcs.encodeToByteArray(value as UByte))
        MoveType.U16 -> output.addAll(bcs.encodeToByteArray(value as UShort))
        MoveType.U32 -> output.addAll(bcs.encodeToByteArray(value as UInt))
        MoveType.U64 -> output.addAll(bcs.encodeToByteArray(value as ULong))
        MoveType.U128 -> output.addAll(bcs.encodeToByteArray(value as UByteArray))
        MoveType.U256 -> output.addAll(bcs.encodeToByteArray(value as UByteArray))
        MoveType.Address -> output.addAll(AccountAddress.fromString(value.toString()).data)
        MoveType.Signer -> error("signer is not a valid pure argument")
        MoveType.Placeholder -> error("Placeholder Move type cannot be encoded as a pure argument")
        is MoveType.Reference -> return encodePure(type.inner, value)
        is MoveType.Vector -> {
          require(value is List<*>) { "Expected List for ${'$'}type, got ${'$'}value" }
          output.writeULEB128(value.size)
          value.forEach { element -> output.addAll(encodePure(type.elementType, element)) }
        }

        is MoveType.Datatype -> {
          val address = canonicalAddress(type.address)
          when {
            address == MOVE_STDLIB &&
              (type.module == "ascii" || type.module == "string") &&
              type.name == "String" -> output.addAll(bcs.encodeToByteArray(value as String))

            address == MOVE_STDLIB && type.module == "option" && type.name == "Option" -> {
              val innerType = type.typeArguments.singleOrNull()?.argument ?: error("Option requires one type argument")
              if (value == null) {
                output.writeULEB128(0)
              } else {
                output.writeULEB128(1)
                output.addAll(encodePure(innerType, value))
              }
            }

            address == SUI_FRAMEWORK && type.module == "object" && (type.name == "ID" || type.name == "UID") ->
              output.addAll(bcs.encodeToByteArray(value as String))

            else -> error("Unsupported pure datatype ${'$'}type")
          }
        }

        is MoveType.IndexedTypeParameter,
        is MoveType.NamedTypeParameter -> error("Type parameters must be resolved before encoding")
      }

      return output.toByteArray()
    }

    public fun parseMoveTypeTag(value: String): TypeTag {
      val parser = TypeTagParser(value)
      return parser.parse()
    }

    private class TypeTagParser(private val source: String) {
      private var index: Int = 0

      fun parse(): TypeTag {
        val parsed = parseType()
        skipWhitespace()
        require(index == source.length) { "Unexpected trailing characters in type tag: ${'$'}source" }
        return parsed
      }

      private fun parseType(): TypeTag {
        skipWhitespace()

        if (tryConsume("vector")) {
          consume('<')
          val inner = parseType()
          consume('>')
          return TypeTag.Vector(inner)
        }

        val identifier = parseIdentifier()
        return when (identifier) {
          "bool" -> TypeTag.Bool
          "u8" -> TypeTag.U8
          "u16" -> TypeTag.U16
          "u32" -> TypeTag.U32
          "u64" -> TypeTag.U64
          "u128" -> TypeTag.U128
          "u256" -> TypeTag.U256
          "address" -> TypeTag.Address
          "signer" -> TypeTag.Signer
          else -> {
            consume(':')
            consume(':')
            val module = parseIdentifier()
            consume(':')
            consume(':')
            val name = parseIdentifier()
            val typeArguments =
              if (peek() == '<') {
                consume('<')
                buildList {
                  while (true) {
                    add(parseType())
                    skipWhitespace()
                    if (peek() == ',') {
                      consume(',')
                      continue
                    }
                    break
                  }
                }.also { consume('>') }
              } else {
                emptyList()
              }

            TypeTag.Struct(
              StructTag(
                address = AccountAddress.fromString(identifier),
                module = module,
                name = name,
                typeParams = typeArguments,
              )
            )
          }
        }
      }

      private fun parseIdentifier(): String {
        skipWhitespace()
        val start = index
        while (index < source.length) {
          val ch = source[index]
          if (ch.isLetterOrDigit() || ch == '_' || ch == 'x') {
            index += 1
          } else {
            break
          }
        }
        require(start != index) { "Expected identifier in type tag: ${'$'}source" }
        return source.substring(start, index)
      }

      private fun tryConsume(value: String): Boolean {
        skipWhitespace()
        if (!source.startsWith(value, index)) return false
        index += value.length
        return true
      }

      private fun consume(expected: Char) {
        skipWhitespace()
        require(peek() == expected) { "Expected '${'$'}expected' in type tag: ${'$'}source" }
        index += 1
      }

      private fun peek(): Char? = source.getOrNull(index)

      private fun skipWhitespace() {
        while (index < source.length && source[index].isWhitespace()) {
          index += 1
        }
      }
    }

    private fun toTypeTag(type: MoveType): TypeTag =
      when (type) {
        MoveType.Bool -> TypeTag.Bool
        MoveType.U8 -> TypeTag.U8
        MoveType.U16 -> TypeTag.U16
        MoveType.U32 -> TypeTag.U32
        MoveType.U64 -> TypeTag.U64
        MoveType.U128 -> TypeTag.U128
        MoveType.U256 -> TypeTag.U256
        MoveType.Address -> TypeTag.Address
        MoveType.Signer -> TypeTag.Signer
        MoveType.Placeholder -> error("Placeholder Move type cannot be converted to a TypeTag")
        is MoveType.Reference -> toTypeTag(type.inner)
        is MoveType.Vector -> TypeTag.Vector(toTypeTag(type.elementType))
        is MoveType.Datatype ->
          TypeTag.Struct(
            StructTag(
              address = AccountAddress.fromString(type.address),
              module = type.module,
              name = type.name,
              typeParams = type.typeArguments.map { toTypeTag(it.argument) },
            )
          )

        is MoveType.IndexedTypeParameter,
        is MoveType.NamedTypeParameter -> error("Type parameters must be resolved before creating TypeTag")
      }

    private fun canonicalAddress(value: String): String =
      AccountAddress.fromString(value).toString()
    """.trimIndent() + "\n"
}
