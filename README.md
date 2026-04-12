# Sui Kotlin Codegen

Kotlin/Native Move client code generation for Sui package summaries.

The tool is modeled after Mysten's TypeScript generator, but it emits Kotlin source that targets the `ksui` PTB APIs. The generated surface is intentionally small:

- one Kotlin file per Move module
- typed module/type/function descriptors
- `PtbDsl` wrappers for Move calls
- hidden `TxContext` handling
- auto-injection for well-known objects like `Clock`
- private function filtering with `none | entry | all`

The repo now ships three distribution surfaces:

- a standalone native CLI
- a JVM/Kotlin Multiplatform generator library
- a Gradle plugin for Kotlin JVM and Kotlin Multiplatform projects

## Build

```bash
./gradlew jvmTest
./gradlew :gradle-plugin:test
./gradlew linkDebugExecutableMacosArm64
```

On Apple Silicon, the native binary lands at:

```text
build/bin/macosArm64/debugExecutable/sui-kotlin-codegen.kexe
```

## Publish Locally

Publish the library and Gradle plugin into `mavenLocal()`:

```bash
./gradlew publishToMavenLocal
```

That publishes:

- the multiplatform core library as `xyz.mcxross.codegen:sui-kotlin-codegen:0.1.0`
- the JVM library variant as `xyz.mcxross.codegen:sui-kotlin-codegen-jvm:0.1.0`
- the Gradle plugin implementation as `xyz.mcxross.codegen:sui-kotlin-codegen-gradle-plugin:0.1.0`
- the Gradle plugin with id `xyz.mcxross.codegen`

## Config

Create `sui-codegen.json`:

```json
{
  "outputDir": "./generated",
  "basePackage": "com.acme.generated",
  "prune": true,
  "privateFunctions": "entry",
  "packages": [
    {
      "package": "@local-pkg/counter",
      "path": "./move/counter"
    }
  ]
}
```

`path` can point either to:

- a local Move package root containing `package_summaries/`
- an exported summary directory containing `root_package_metadata.json`

## Usage

Generate with the native binary:

```bash
./build/bin/macosArm64/debugExecutable/sui-kotlin-codegen.kexe generate
```

Or point at another config file:

```bash
./build/bin/macosArm64/debugExecutable/sui-kotlin-codegen.kexe generate --config ./sui-codegen.json
```

## Gradle Plugin

The Gradle plugin runs the generator in-process and adds the generated sources to the right Kotlin source set automatically:

- Kotlin/JVM projects -> `main`
- Kotlin Multiplatform projects -> `commonMain`

### Kotlin/JVM

`settings.gradle.kts`:

```kotlin
pluginManagement {
  repositories {
    mavenLocal()
    gradlePluginPortal()
    mavenCentral()
  }
}

dependencyResolutionManagement {
  repositories {
    mavenLocal()
    mavenCentral()
  }
}
```

`build.gradle.kts`:

```kotlin
plugins {
  kotlin("jvm") version "2.3.0"
  id("xyz.mcxross.codegen") version "0.1.0"
}

suiCodegen {
  basePackage.set("com.acme.generated")

  packageConfig("counter") {
    packageId.set("@local-pkg/counter")
    path.set(layout.projectDirectory.dir("move/counter"))
  }
}

dependencies {
  implementation("xyz.mcxross.ksui:ksui-jvm:<ksui-version>")
  implementation("xyz.mcxross.bcs:bcs:<bcs-version>")
}
```

Generated sources land in:

```text
build/generated/source/suiCodegen/main/kotlin
```

### Kotlin Multiplatform

`build.gradle.kts`:

```kotlin
plugins {
  kotlin("multiplatform") version "2.3.0"
  id("xyz.mcxross.codegen") version "0.1.0"
}

kotlin {
  jvm()
  iosArm64()
  iosSimulatorArm64()

  sourceSets {
    commonMain.dependencies {
      implementation("xyz.mcxross.ksui:ksui:<ksui-version>")
      implementation("xyz.mcxross.bcs:bcs:<bcs-version>")
    }
  }
}

suiCodegen {
  basePackage.set("com.acme.generated")

  packageConfig("counter") {
    packageId.set("@local-pkg/counter")
    path.set(layout.projectDirectory.dir("move/counter"))
  }
}
```

Generated sources land in:

```text
build/generated/source/suiCodegen/commonMain/kotlin
```

### Notes

- The generated sources import `ksui` and `bcs`, so consuming projects need both dependencies.
- If you are using the local SDK from `~/dev/ksui`, publish that SDK to `mavenLocal()` first or include it as a composite build.
- The plugin exposes a `generateSuiCodegen` task if you want to run generation explicitly.

## Generated Shape

For a Move module like `counter`, the generator emits a Kotlin object similar to:

```kotlin
public object CounterModule {
  public object Types
  public object Functions

  public fun create(dsl: PtbDsl, packageId: String = DEFAULT_PACKAGE): Argument.Result
  public fun increment(
    dsl: PtbDsl,
    counter: MoveInput<String>,
    packageId: String = DEFAULT_PACKAGE,
  ): Argument.Result
}
```

The `MoveInput<T>` overload keeps PTB composition possible, and the raw overloads keep the common path terse.
