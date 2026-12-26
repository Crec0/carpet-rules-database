package dev.crec.generator.providers

import okhttp3.Cache
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException

// GitHub Actions caches ETag and Last-Modified headers between scans.
private val client =
    OkHttpClient
        .Builder()
        .cache(Cache(File("build/metadata/http"), 64L * 1024 * 1024))
        .retryOnConnectionFailure(false)
        .build()

// Keep credentials and downloaded binaries out of the shared metadata cache.
private val uncached = client.newBuilder().cache(null).build()
private val userAgent =
    requireNotNull(
        HttpStatusException::class.java.getResource("/user-agent.txt"),
    ).readText().trim()
private val paused = mutableSetOf<String>()
private var nextRequest = 0L

internal class HttpStatusException(
    val status: Int,
    url: String,
) : IOException("HTTP $status for $url")

internal fun request(
    url: String,
    metadata: Boolean = false,
): Response {
    val builder = Request.Builder().url(url).header("User-Agent", userAgent)
    val host = builder.build().url.host
    check(host !in paused) { "Requests paused for $host until next run" }
    if (host == "api.github.com") {
        System.getenv("GITHUB_TOKEN")?.let {
            builder.header("Authorization", "Bearer $it")
        }
    }
    val request = builder.build()
    val transport = if (metadata && request.header("Authorization") == null) client else uncached
    repeat(3) { attempt ->
        Thread.sleep((nextRequest - System.nanoTime()).coerceAtLeast(0) / 1_000_000)
        nextRequest = System.nanoTime() + 1_100_000_000L
        val response = transport.newCall(request).execute()
        val code = response.code
        if (response.header("X-RateLimit-Remaining") == "0") {
            paused.add(host)
        }
        if (response.isSuccessful) return response
        response.close()
        if (code == 429 || code == 403 || response.header("Retry-After") != null) {
            paused.add(host)
            throw IOException("HTTP $code, pausing $host for this run")
        }
        if (code !in 500..599 || attempt == 2) {
            throw HttpStatusException(code, url)
        }
        Thread.sleep(2000L shl attempt)
    }
    error("Request attempts exhausted")
}
