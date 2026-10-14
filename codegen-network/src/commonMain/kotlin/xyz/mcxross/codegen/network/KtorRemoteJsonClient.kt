package xyz.mcxross.codegen.network

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.ResponseException
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.runBlocking
import xyz.mcxross.codegen.core.RemoteJsonClient
import xyz.mcxross.codegen.core.RemoteJsonResponse

/** Shared HTTP transport for CLI and Gradle composition roots. */
public class KtorRemoteJsonClient : RemoteJsonClient, AutoCloseable {
  private val client: HttpClient = HttpClient {
    expectSuccess = true
    install(HttpTimeout) { requestTimeoutMillis = 20_000 }
  }

  override fun get(url: String): RemoteJsonResponse =
    request(url) {
      runBlocking {
        val response = client.get(url)
        RemoteJsonResponse(response.bodyAsText(), response.headers["X-Aptos-Cursor"])
      }
    }

  override fun post(url: String, body: String): String =
    request(url) {
      runBlocking {
        client
          .post(url) {
            contentType(ContentType.Application.Json)
            setBody(body)
          }
          .bodyAsText()
      }
    }

  override fun close(): Unit = client.close()

  private fun <T> request(url: String, block: () -> T): T =
    try {
      block()
    } catch (error: ResponseException) {
      throw IllegalArgumentException(
        "On-chain request returned HTTP ${error.response.status.value}: $url"
      )
    } catch (error: Exception) {
      throw IllegalArgumentException("On-chain request failed for $url: ${error.message}")
    }
}
