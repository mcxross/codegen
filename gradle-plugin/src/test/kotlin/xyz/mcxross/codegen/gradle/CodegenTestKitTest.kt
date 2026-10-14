package xyz.mcxross.codegen.gradle

import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertTrue
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome

class CodegenTestKitTest {
  @Test
  fun `on-chain target fetches again on the next Gradle run`() {
    val calls = AtomicInteger()
    val abi = File("../test-fixtures/aptos/counter.json").readBytes()
    val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    server.createContext("/v1/accounts/0x42/module/counter") { exchange ->
      calls.incrementAndGet()
      exchange.responseHeaders.add("Content-Type", "application/json")
      exchange.sendResponseHeaders(200, abi.size.toLong())
      exchange.responseBody.use { it.write(abi) }
    }
    server.start()
    try {
      val project = Files.createTempDirectory("codegen-network-testkit").toFile()
      val kotlinVersion = System.getProperty("codegen.kotlinVersion")
      File(project, "settings.gradle.kts").writeText("rootProject.name = \"network-consumer\"\n")
      File(project, "build.gradle.kts")
        .writeText(
          """
        plugins {
          id("org.jetbrains.kotlin.jvm") version "$kotlinVersion"
          id("xyz.mcxross.codegen")
        }

        codegen {
          aptos {
            target("counter") {
              input.onChainModule("0x42", "counter", "custom", "http://127.0.0.1:${server.address.port}/v1")
            }
          }
        }
      """
            .trimIndent()
        )
      fun run() =
        GradleRunner.create()
          .withProjectDir(project)
          .withArguments("generateCodegenAptosCounter", "--configuration-cache")
          .withPluginClasspath()
          .build()
      assertTrue(run().task(":generateCodegenAptosCounter")?.outcome == TaskOutcome.SUCCESS)
      val second = run()
      assertTrue(
        second.task(":generateCodegenAptosCounter")?.outcome == TaskOutcome.SUCCESS,
        second.output,
      )
      assertTrue(calls.get() == 2)
    } finally {
      server.stop(0)
    }
  }

  @Test
  fun `two independent targets generate and become up to date`() {
    val project = Files.createTempDirectory("codegen-testkit").toFile()
    File(project, "settings.gradle.kts").writeText("rootProject.name = \"consumer\"\n")
    val kotlinVersion = System.getProperty("codegen.kotlinVersion")
    File(project, "build.gradle.kts")
      .writeText(
        """
      plugins {
        id("org.jetbrains.kotlin.jvm") version "$kotlinVersion"
        id("xyz.mcxross.codegen")
      }

      repositories { mavenCentral(); mavenLocal() }

      codegen {
        basePackage.set("com.acme.generated")
        sui {
          target("counter") {
            input.packageSummaries(layout.projectDirectory.dir("sui"))
            packageId.set("@test/testpkg")
          }
        }
        aptos {
          target("counter") {
            input.moduleAbi(layout.projectDirectory.file("aptos/counter.json"))
          }
        }
      }
    """
          .trimIndent()
      )
    val sourceRoot = File("../test-fixtures")
    require(sourceRoot.isDirectory)
    sourceRoot.resolve("testpkg").copyRecursively(File(project, "sui"), overwrite = true)
    File(project, "aptos").mkdirs()
    sourceRoot.resolve("aptos/counter.json").copyTo(File(project, "aptos/counter.json"))
    fun run() =
      GradleRunner.create()
        .withProjectDir(project)
        .withArguments("generateCodegen", "--configuration-cache", "--stacktrace")
        .withPluginClasspath()
        .build()

    val first = run()
    assertTrue(first.task(":generateCodegenSuiCounter")?.outcome == TaskOutcome.SUCCESS)
    assertTrue(first.task(":generateCodegenAptosCounter")?.outcome == TaskOutcome.SUCCESS)
    assertTrue(
      File(
          project,
          "build/generated/codegen/main/sui/counter/kotlin/com/acme/generated/sui/counter/Counter.kt",
        )
        .exists()
    )
    assertTrue(
      File(
          project,
          "build/generated/codegen/main/aptos/counter/kotlin/com/acme/generated/aptos/counter/Counter.kt",
        )
        .exists()
    )
    val aptosSource =
      project.walkTopDown().single { it.name == "Counter.kt" && "/aptos/" in it.path }.readText()
    assertTrue(
      "public fun" in aptosSource && "EntryCall" in aptosSource && "ViewRequest<" in aptosSource,
      aptosSource,
    )
    val second = run()
    assertTrue(second.output.contains("Reusing configuration cache"), second.output)
    assertTrue(second.task(":generateCodegenSuiCounter")?.outcome == TaskOutcome.UP_TO_DATE)
    assertTrue(second.task(":generateCodegenAptosCounter")?.outcome == TaskOutcome.UP_TO_DATE)
    File(project, "aptos/counter.json").appendText("\n")
    val changedAptos = run()
    assertTrue(changedAptos.task(":generateCodegenAptosCounter")?.outcome == TaskOutcome.SUCCESS)
    assertTrue(changedAptos.task(":generateCodegenSuiCounter")?.outcome == TaskOutcome.UP_TO_DATE)
  }

  @Test
  fun `multiplatform plugin order and source set override work`() {
    val project = Files.createTempDirectory("codegen-kmp-testkit").toFile()
    File(project, "settings.gradle.kts").writeText("rootProject.name = \"kmp-consumer\"\n")
    val kotlinVersion = System.getProperty("codegen.kotlinVersion")
    File(project, "build.gradle.kts")
      .writeText(
        """
      plugins {
        id("xyz.mcxross.codegen")
        id("org.jetbrains.kotlin.multiplatform") version "$kotlinVersion"
      }

      kotlin { jvm() }

      codegen {
        basePackage.set("com.acme.generated")
        aptos {
          target("counter") {
            sourceSet.set("jvmMain")
            input.moduleAbi(layout.projectDirectory.file("counter.json"))
          }
        }
      }
    """
          .trimIndent()
      )
    File("../test-fixtures/aptos/counter.json").copyTo(File(project, "counter.json"))
    val result =
      GradleRunner.create()
        .withProjectDir(project)
        .withArguments("generateCodegen", "--configuration-cache")
        .withPluginClasspath()
        .build()
    assertTrue(result.task(":generateCodegenAptosCounter")?.outcome == TaskOutcome.SUCCESS)
    assertTrue(
      File(
          project,
          "build/generated/codegen/jvmMain/aptos/counter/kotlin/com/acme/generated/aptos/counter/Counter.kt",
        )
        .exists()
    )
  }

  @Test
  fun `target cache entry is reusable after checkout relocation`() {
    val testKit = Files.createTempDirectory("codegen-relocation-cache").toFile()
    val kotlinVersion = System.getProperty("codegen.kotlinVersion")
    fun createProject(): File {
      val project = Files.createTempDirectory("codegen-relocated-project").toFile()
      File(project, "settings.gradle.kts").writeText("rootProject.name = \"relocated-consumer\"\n")
      File(project, "build.gradle.kts")
        .writeText(
          """
        plugins {
          id("org.jetbrains.kotlin.jvm") version "$kotlinVersion"
          id("xyz.mcxross.codegen")
        }

        codegen {
          basePackage.set("com.acme.generated")
          aptos {
            target("counter") {
              input.moduleAbi(layout.projectDirectory.file("counter.json"))
            }
          }
        }
      """
            .trimIndent()
        )
      File("../test-fixtures/aptos/counter.json").copyTo(File(project, "counter.json"))
      return project
    }
    fun run(project: File) =
      GradleRunner.create()
        .withProjectDir(project)
        .withTestKitDir(testKit)
        .withArguments("generateCodegenAptosCounter", "--build-cache")
        .withPluginClasspath()
        .build()

    val first = run(createProject())
    assertTrue(first.task(":generateCodegenAptosCounter")?.outcome == TaskOutcome.SUCCESS)
    val relocated = createProject()
    val second = run(relocated)
    assertTrue(
      second.task(":generateCodegenAptosCounter")?.outcome == TaskOutcome.FROM_CACHE,
      second.output,
    )
    assertTrue(
      File(
          relocated,
          "build/generated/codegen/main/aptos/counter/kotlin/com/acme/generated/aptos/counter/Counter.kt",
        )
        .exists()
    )
  }

  @Test
  fun `symlinked output roots fail before generation`() {
    val project = Files.createTempDirectory("codegen-output-alias").toFile()
    val kotlinVersion = System.getProperty("codegen.kotlinVersion")
    File(project, "settings.gradle.kts").writeText("rootProject.name = \"alias-consumer\"\n")
    File(project, "build.gradle.kts")
      .writeText(
        """
      plugins {
        id("org.jetbrains.kotlin.jvm") version "$kotlinVersion"
        id("xyz.mcxross.codegen")
      }

      codegen {
        sui {
          target("counter") {
            input.packageSummaries(layout.projectDirectory.dir("sui"))
            packageId.set("@test/testpkg")
          }
        }
        aptos {
          target("counter") {
            input.moduleAbi(layout.projectDirectory.file("counter.json"))
          }
        }
      }
    """
          .trimIndent()
      )
    File("../test-fixtures/testpkg").copyRecursively(File(project, "sui"))
    File("../test-fixtures/aptos/counter.json").copyTo(File(project, "counter.json"))
    val base = File(project, "build/generated/codegen/main")
    File(base, "sui").mkdirs()
    Files.createSymbolicLink(File(base, "aptos").toPath(), File("sui").toPath())

    val result =
      GradleRunner.create()
        .withProjectDir(project)
        .withArguments("generateCodegen")
        .withPluginClasspath()
        .buildAndFail()
    assertTrue(result.output.contains("Overlapping codegen output roots"), result.output)
    assertTrue(!File(base, "sui/counter").exists())
  }
}
