package xyz.mcxross.codegen.aptos

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okio.Path
import xyz.mcxross.codegen.core.BackendId
import xyz.mcxross.codegen.core.ChainBackend
import xyz.mcxross.codegen.core.CodegenVersion
import xyz.mcxross.codegen.core.Diagnostic
import xyz.mcxross.codegen.core.GeneratedFile
import xyz.mcxross.codegen.core.PlanningContext
import xyz.mcxross.codegen.core.PlanningResult
import xyz.mcxross.codegen.core.RuntimeRequirement
import xyz.mcxross.codegen.core.TargetName
import xyz.mcxross.codegen.core.TargetPlan
import xyz.mcxross.codegen.core.KotlinWriter
import xyz.mcxross.codegen.core.moduleObjectName
import xyz.mcxross.codegen.core.quote
import xyz.mcxross.codegen.core.safeIdentifier
import xyz.mcxross.codegen.core.snakeToCamel
import xyz.mcxross.codegen.core.validateExplicitSymbol
import xyz.mcxross.codegen.move.ModuleId
import xyz.mcxross.codegen.move.MoveType
import xyz.mcxross.codegen.move.MoveTypeArgument

@Serializable
public enum class AptosFunctionKind {
  @SerialName("entry") ENTRY,
  @SerialName("view") VIEW,
}

@Serializable
public data class AptosOptions(public val functions: Set<AptosFunctionKind>? = null)

@Serializable
public data class AptosInput(
  public val kind: String,
  public val path: String? = null,
  public val address: String? = null,
  public val module: String? = null,
  public val network: String? = null,
  public val url: String? = null,
)

@Serializable
public data class AptosKotlinOptions(public val symbols: Map<String, String> = emptyMap())

@Serializable
public data class AptosTarget(
  public val input: AptosInput,
  public val options: AptosOptions = AptosOptions(),
  public val kotlin: AptosKotlinOptions = AptosKotlinOptions(),
)

@Serializable
public data class AptosConfiguration(
  public val options: AptosOptions = AptosOptions(),
  public val targets: Map<String, AptosTarget>,
)

@Serializable
internal data class ModuleAbi(
  val address: String,
  val name: String,
  @SerialName("exposed_functions") val exposedFunctions: List<FunctionAbi> = emptyList(),
  val structs: List<StructAbi> = emptyList(),
)

@Serializable
internal data class FunctionAbi(
  val name: String,
  val visibility: String,
  @SerialName("is_entry") val isEntry: Boolean = false,
  @SerialName("is_view") val isView: Boolean = false,
  @SerialName("generic_type_params") val genericTypeParams: List<JsonObject> = emptyList(),
  val params: List<String> = emptyList(),
  @SerialName("return") val returns: List<String> = emptyList(),
)

@Serializable
internal data class StructAbi(
  val name: String,
  val fields: List<FieldAbi> = emptyList(),
)

@Serializable
internal data class FieldAbi(val name: String, val type: String)

public object AptosBackend : ChainBackend<AptosConfiguration> {
  override val id: BackendId = BackendId("aptos")
  override val configurationSerializer: KSerializer<AptosConfiguration> = AptosConfiguration.serializer()
  private val abiJson = Json { ignoreUnknownKeys = true }

  override fun plan(configuration: AptosConfiguration, context: PlanningContext): PlanningResult {
    val targets = mutableListOf<TargetPlan>()
    val diagnostics = mutableListOf<Diagnostic>()
    for ((rawName, target) in configuration.targets.toList().sortedBy { it.first }) {
      val name = try { TargetName(rawName) } catch (error: IllegalArgumentException) {
        diagnostics += Diagnostic(error.message ?: "Invalid target name", location = "chains.aptos.targets.$rawName")
        continue
      }
      val identity = "aptos:$name"
      if (target.input.kind !in setOf("moduleAbi", "moduleAbiDirectory", "accountModules", "onChainModule")) {
        diagnostics += Diagnostic("Unknown Aptos input kind: ${target.input.kind}", identity)
        continue
      }
      val inputPath = target.input.path?.let(context::resolve)
      try {
        val modules = if (target.input.kind in setOf("accountModules", "onChainModule")) {
          require(inputPath == null) { "On-chain Aptos input cannot have path" }
          AptosNetworkDiscovery.fetch(context, target.input).map(::parseAbi)
        } else {
          require(target.input.address == null && target.input.module == null && target.input.network == null && target.input.url == null) {
            "Local Aptos input cannot specify network fields"
          }
          val path = requireNotNull(inputPath) { "${target.input.kind} requires path" }
          val files = inputFiles(context, target.input.kind, path)
          require(files.isNotEmpty()) { "No JSON module ABIs found at $path" }
          files.map { file -> parseAbi(context.fileSystem.read(file) { readUtf8() }) }
        }
        require(modules.isNotEmpty()) { "No Aptos module ABIs found for ${target.input.address ?: inputPath}" }
        val addresses = modules.map { canonicalAddress(it.address) }.toSet()
        require(addresses.size == 1) { "Aptos target $name contains multiple publishing addresses: $addresses" }
        val packageName = "${context.basePackage}.aptos.$name"
        val selected = target.options.functions ?: configuration.options.functions ?: setOf(AptosFunctionKind.ENTRY, AptosFunctionKind.VIEW)
        val output = mutableListOf<GeneratedFile>()
        val symbols = mutableSetOf<String>()
        val usedOverrides = mutableSetOf<String>()
        for (module in modules.sortedWith(compareBy({ canonicalAddress(it.address) }, { it.name }))) {
          val sourceIdentity = "${canonicalAddress(module.address)}::${module.name}"
          val symbolOverride = target.kotlin.symbols[sourceIdentity]
          if (symbolOverride != null) usedOverrides += sourceIdentity
          val objectName = symbolOverride?.let(::validateExplicitSymbol) ?: moduleObjectName(module.name)
          require(symbols.add(objectName.lowercase())) { "Aptos module name collision: $objectName" }
          val source = renderModule(module, packageName, selected, objectName)
          output += GeneratedFile("${packageName.replace('.', '/')}/${objectName.removeSuffix("Module")}.kt", source)
        }
        require(usedOverrides == target.kotlin.symbols.keys) { "Unknown Aptos symbol override identities: ${target.kotlin.symbols.keys - usedOverrides}" }
        targets += TargetPlan(id, name, output, listOf(RuntimeRequirement("xyz.mcxross.codegen:runtime-aptos", CodegenVersion.value)))
      } catch (error: IllegalArgumentException) {
        diagnostics += Diagnostic(error.message ?: "Invalid Aptos ABI", identity, inputPath?.toString() ?: target.input.address)
      } catch (error: kotlinx.serialization.SerializationException) {
        diagnostics += Diagnostic(error.message ?: "Invalid Aptos ABI", identity, inputPath?.toString() ?: target.input.address)
      } catch (error: okio.IOException) {
        diagnostics += Diagnostic(error.message ?: "Cannot read Aptos ABI", identity, inputPath?.toString() ?: target.input.address)
      }
    }
    return PlanningResult(targets, diagnostics)
  }

  private fun inputFiles(context: PlanningContext, kind: String, path: Path): List<Path> {
    require(context.fileSystem.exists(path)) { "Aptos ABI input does not exist: $path" }
    return if (kind == "moduleAbi") listOf(path) else context.fileSystem.list(path).filter { it.name.endsWith(".json") }.sortedBy { it.name }
  }

  private fun parseAbi(content: String): ModuleAbi {
    val root = abiJson.parseToJsonElement(content).jsonObject
    val abi = (root["abi"] ?: root).jsonObject
    return abiJson.decodeFromJsonElement(ModuleAbi.serializer(), abi)
  }

  private fun renderModule(module: ModuleAbi, packageName: String, selected: Set<AptosFunctionKind>, objectName: String): String {
    val address = canonicalAddress(module.address)
    require(Regex("[A-Za-z_][A-Za-z0-9_]*").matches(module.name)) { "Invalid Aptos module name: ${module.name}" }
    val writer = KotlinWriter()
    writer.line("package $packageName")
    writer.line()
    writer.line("import xyz.mcxross.codegen.runtime.aptos.AptosFieldDescriptor")
    writer.line("import xyz.mcxross.codegen.runtime.aptos.AptosStructDescriptor")
    writer.line("import xyz.mcxross.codegen.runtime.aptos.EntryCall")
    writer.line("import xyz.mcxross.codegen.runtime.aptos.ViewRequest")
    writer.line("import xyz.mcxross.kaptos.model.AccountAddress")
    writer.line("import xyz.mcxross.kaptos.model.TypeTag")
    writer.line("import xyz.mcxross.kaptos.move.MoveArgument")
    writer.line("import kotlinx.serialization.json.*")
    writer.line()
    writer.line("public object $objectName {")
    writer.indented {
      line("public const val ADDRESS: String = ${quote(address)}")
      line("public const val MODULE_NAME: String = ${quote(module.name)}")
      line("public object Types {")
      indented {
        val typeSymbols = mutableSetOf<String>()
        for (struct in module.structs) {
          val symbol = safeIdentifier(struct.name)
          require(typeSymbols.add(symbol.lowercase())) { "Aptos struct symbol collision: ${module.name}::$symbol" }
          line("public val $symbol: AptosStructDescriptor = AptosStructDescriptor(ADDRESS, MODULE_NAME, ${quote(struct.name)}, listOf(")
          indented { struct.fields.forEach { line("AptosFieldDescriptor(${quote(it.name)}, ${quote(it.type)}),") } }
          line("))")
        }
      }
      line("}")
      val functionSymbols = mutableSetOf<String>()
      for (function in module.exposedFunctions) {
        val entry = function.isEntry && AptosFunctionKind.ENTRY in selected
        val view = function.isView && AptosFunctionKind.VIEW in selected
        if (!entry && !view) continue
        if (entry) renderFunction(this, module, function, false, functionSymbols)
        if (view) renderFunction(this, module, function, true, functionSymbols)
      }
    }
    writer.line("}")
    return writer.toString()
  }

  private fun renderFunction(writer: KotlinWriter, module: ModuleAbi, function: FunctionAbi, view: Boolean, symbols: MutableSet<String>) {
    val rawName = snakeToCamel(function.name) + if (function.isEntry && function.isView) if (view) "View" else "Entry" else ""
    val name = safeIdentifier(rawName)
    require(symbols.add(name.lowercase())) { "Aptos function symbol collision: ${module.name}::$name" }
    var signers = 0
    val parameters = mutableListOf<Pair<String, MoveType>>()
    for ((index, rawType) in function.params.withIndex()) {
      val type = parseType(rawType)
      if (isSigner(type)) {
        require(parameters.isEmpty()) { "Signer must precede value arguments in ${module.name}::${function.name}" }
        signers++
      } else parameters += "arg$index" to type
    }
    require(!view || signers == 0) { "View function ${module.name}::${function.name} cannot require signers" }
    val params = parameters.joinToString(", ") { (arg, type) -> "$arg: ${kotlinType(type)}" }
    val generic = if (function.genericTypeParams.isNotEmpty()) "typeArguments: List<TypeTag>, " else ""
    val signature = "$generic$params"
    val args = parameters.joinToString(", ") { (arg, type) -> encode(type, arg) }
    val functionId = "${canonicalAddress(module.address)}::${module.name}::${function.name}"
    val call = quote(functionId)
    val typeArgs = if (generic.isEmpty()) "emptyList()" else "typeArguments"
    val prefix = if (signature.isEmpty()) "" else "$signature"
    if (!view) {
      writer.line("public fun $name($prefix): EntryCall {")
      writer.indented {
        if (generic.isNotEmpty()) line("require(typeArguments.size == ${function.genericTypeParams.size})")
        line("return EntryCall($call, $typeArgs, listOf($args), $signers)")
      }
      writer.line("}")
    } else {
      require(function.returns.size <= 1) { "Multiple view returns are unsupported in ${module.name}::${function.name}" }
      val returnType = function.returns.singleOrNull()?.let(::parseType)
      val kotlinReturn = returnType?.let(::kotlinType) ?: "Unit"
      writer.line("public fun $name($prefix): ViewRequest<$kotlinReturn> {")
      writer.indented {
        if (generic.isNotEmpty()) line("require(typeArguments.size == ${function.genericTypeParams.size})")
        val decoded = if (returnType == null) "Unit" else decode(returnType, "result.values.single()")
        line("return ViewRequest($call, $typeArgs, listOf($args)) { result -> $decoded }")
      }
      writer.line("}")
    }
  }
}

private fun canonicalAddress(raw: String): String {
  require(Regex("0x[0-9a-fA-F]{1,64}").matches(raw)) { "Invalid Aptos address: $raw" }
  return "0x" + raw.removePrefix("0x").trimStart('0').ifEmpty { "0" }.lowercase()
}

private fun isSigner(type: MoveType): Boolean = when (type) {
  MoveType.Signer -> true
  is MoveType.Reference -> isSigner(type.inner)
  else -> false
}

private fun parseType(raw: String): MoveType {
  val value = raw.trim()
  if (value.startsWith("&mut ")) return MoveType.Reference(true, parseType(value.removePrefix("&mut ")))
  if (value.startsWith("&")) return MoveType.Reference(false, parseType(value.removePrefix("&")))
  if (value.startsWith("vector<") && value.endsWith('>')) return MoveType.Vector(parseType(value.substring(7, value.length - 1)))
  if (Regex("T[0-9]+").matches(value)) return MoveType.IndexedTypeParameter(value.drop(1).toInt())
  return when (value) {
    "bool" -> MoveType.Bool
    "u8" -> MoveType.U8
    "u16" -> MoveType.U16
    "u32" -> MoveType.U32
    "u64" -> MoveType.U64
    "u128" -> MoveType.U128
    "u256" -> MoveType.U256
    "address" -> MoveType.Address
    "signer" -> MoveType.Signer
    else -> {
      val head = value.substringBefore('<')
      val parts = head.split("::")
      require(parts.size == 3) { "Unsupported Aptos Move type: $raw" }
      val args = if ('<' in value) {
        require(value.endsWith('>')) { "Malformed Aptos Move type: $raw" }
        splitTypeArguments(value.substringAfter('<').dropLast(1)).map { MoveTypeArgument(false, parseType(it)) }
      } else emptyList()
      MoveType.Datatype(ModuleId(canonicalAddress(parts[0]), parts[1]), parts[2], args)
    }
  }
}

private fun splitTypeArguments(value: String): List<String> {
  var depth = 0
  var start = 0
  val result = mutableListOf<String>()
  value.forEachIndexed { index, ch ->
    when (ch) {
      '<' -> depth++
      '>' -> depth--
      ',' -> if (depth == 0) { result += value.substring(start, index).trim(); start = index + 1 }
    }
    require(depth >= 0) { "Malformed type arguments: $value" }
  }
  require(depth == 0) { "Malformed type arguments: $value" }
  result += value.substring(start).trim()
  return result
}

private fun kotlinType(type: MoveType): String = when (type) {
  MoveType.Bool -> "Boolean"
  MoveType.U8 -> "UByte"
  MoveType.U16 -> "UShort"
  MoveType.U32 -> "UInt"
  MoveType.U64 -> "ULong"
  MoveType.U128, MoveType.U256 -> "String"
  MoveType.Address -> "AccountAddress"
  is MoveType.Vector -> "List<${kotlinType(type.elementType)}>"
  is MoveType.Datatype -> when {
    type.module.address == "0x1" && type.module.name == "string" && type.name == "String" -> "String"
    type.module.address == "0x1" && type.module.name == "option" && type.name == "Option" && type.typeArguments.size == 1 -> "${kotlinType(type.typeArguments.single().argument)}?"
    else -> throw IllegalArgumentException("Unsupported Aptos argument type: $type")
  }
  else -> throw IllegalArgumentException("Unsupported Aptos argument type: $type")
}

private fun encode(type: MoveType, value: String): String = when (type) {
  MoveType.Bool -> "MoveArgument.Bool($value)"
  MoveType.U8 -> "MoveArgument.U8($value)"
  MoveType.U16 -> "MoveArgument.U16($value)"
  MoveType.U32 -> "MoveArgument.U32($value)"
  MoveType.U64 -> "MoveArgument.U64($value)"
  MoveType.U128 -> "MoveArgument.U128($value)"
  MoveType.U256 -> "MoveArgument.U256($value)"
  MoveType.Address -> "MoveArgument.Address($value)"
  is MoveType.Vector -> "MoveArgument.Vector($value.map { element -> ${encode(type.elementType, "element")} })"
  is MoveType.Datatype -> when {
    type.module.address == "0x1" && type.module.name == "string" && type.name == "String" -> "MoveArgument.StringValue($value)"
    type.module.address == "0x1" && type.module.name == "option" && type.name == "Option" && type.typeArguments.size == 1 -> "MoveArgument.Option($value?.let { element -> ${encode(type.typeArguments.single().argument, "element")} })"
    else -> throw IllegalArgumentException("Unsupported Aptos argument type: $type")
  }
  else -> throw IllegalArgumentException("Unsupported Aptos argument type: $type")
}

private fun decode(type: MoveType, value: String): String = when (type) {
  MoveType.Bool -> "$value.jsonPrimitive.boolean"
  MoveType.U8 -> "$value.jsonPrimitive.content.toUByte()"
  MoveType.U16 -> "$value.jsonPrimitive.content.toUShort()"
  MoveType.U32 -> "$value.jsonPrimitive.content.toUInt()"
  MoveType.U64 -> "$value.jsonPrimitive.content.toULong()"
  MoveType.U128, MoveType.U256 -> "$value.jsonPrimitive.content"
  MoveType.Address -> "AccountAddress.fromString($value.jsonPrimitive.content)"
  is MoveType.Vector -> "$value.jsonArray.map { element -> ${decode(type.elementType, "element")} }"
  is MoveType.Datatype -> if (type.module.address == "0x1" && type.module.name == "string" && type.name == "String") "$value.jsonPrimitive.content" else throw IllegalArgumentException("Unsupported Aptos view return type: $type")
  else -> throw IllegalArgumentException("Unsupported Aptos view return type: $type")
}
