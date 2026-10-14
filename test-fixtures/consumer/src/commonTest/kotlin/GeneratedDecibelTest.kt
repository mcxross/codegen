import conformance.aptos.decibel.UsdcModule
import kotlin.test.*
import xyz.mcxross.codegen.runtime.aptos.AptosEnumDescriptor

class GeneratedDecibelTest {
  @Test
  fun eventEnumKeepsVariantAndFieldOrder() {
    val event = assertIs<AptosEnumDescriptor>(UsdcModule.Types.UsdcMintEvent)
    assertEquals(UsdcModule.ADDRESS, event.address)
    assertEquals("UsdcMintEvent", event.name)
    assertEquals(listOf("V1"), event.variants.map { it.name })
    assertEquals(
      listOf("account", "amount", "is_restricted_mint"),
      event.variants.single().fields.map { it.name },
    )
    assertEquals(listOf("address", "u64", "bool"), event.variants.single().fields.map { it.type })
  }
}
