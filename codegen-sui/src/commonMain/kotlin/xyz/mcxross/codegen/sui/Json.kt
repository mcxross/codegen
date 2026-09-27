package xyz.mcxross.codegen.sui

import kotlinx.serialization.json.Json

internal val json =
  Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    prettyPrint = true
  }
