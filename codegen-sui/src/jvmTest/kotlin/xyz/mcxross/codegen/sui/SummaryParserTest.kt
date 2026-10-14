package xyz.mcxross.codegen.sui

import kotlin.test.Test
import kotlin.test.assertEquals

class SummaryParserTest {
  @Test
  fun parsesLargeUnsignedSummaryIndexes() {
    val summary =
      SummaryParser.parseModuleSummary(
        """
        {
          "id": { "address": "std", "name": "macros" },
          "doc": null,
          "functions": {
            "do": {
              "index": 18446744073709551615,
              "doc": null,
              "visibility": "Public",
              "entry": false,
              "type_parameters": [],
              "parameters": [],
              "return_": []
            }
          },
          "structs": {},
          "enums": {}
        }
        """
          .trimIndent()
      )
    assertEquals(ULong.MAX_VALUE, summary.functions.getValue("do").index)
  }
}
