package dev.crec.generator.providers

import okhttp3.Cache
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.TimeMark
import kotlin.time.TimeSource

private val client =
    OkHttpClient
        .Builder()
        .cache(Cache(File("build/metadata/http"), 64L * 1024 * 1024))
        .eventListenerFactory { RequestLog(it.request()) }
        .retryOnConnectionFailure(false)
        .build()

private val uncached = client.newBuilder().cache(null).build()
private val userAgent =
    requireNotNull(
        HttpStatusException::class.java.getResource("/user-agent.txt"),
    ).readText().trim()
private val paused = mutableSetOf<String>()
private var nextRequest = 0L

private fun HttpUrl.destination() = host + encodedPath

internal class RequestLog(
    request: Request,
    private val log: (String) -> Unit = ::println,
) : EventListener() {
    companion object {
        private val timeouts = AtomicInteger()
        val timeoutCount get() = timeouts.get()
    }

    private val attempt = request.tag<String>() ?: "1"
    private val label = "${request.method} ${request.url.destination()} attempt=$attempt"
    private lateinit var start: TimeMark
    private var status: Int? = null
    private var cached = false

    override fun callStart(call: Call) {
        start = TimeSource.Monotonic.markNow()
        log("[http] start $label")
    }

    override fun responseHeadersEnd(
        call: Call,
        response: Response,
    ) {
        status = response.code
        cached = false
    }

    override fun cacheHit(
        call: Call,
        response: Response,
    ) {
        status = response.code
        cached = true
    }

    override fun callEnd(call: Call) = finish("end")

    override fun callFailed(
        call: Call,
        ioe: IOException,
    ) {
        val timeout =
            generateSequence<Throwable>(ioe) { it.cause }.any {
                it is SocketTimeoutException || (it is InterruptedIOException && it.message == "timeout")
            }
        if (timeout) timeouts.incrementAndGet()
        finish(if (timeout) "timeout" else "failed", " error=${ioe.javaClass.simpleName}")
    }

    private fun finish(
        result: String,
        error: String = "",
    ) {
        val elapsed = start.elapsedNow().inWholeMilliseconds
        log("[http] $result $label status=${status ?: "-"} cache=$cached elapsed=${elapsed}ms$error")
    }
}

internal class HttpStatusException(
    val status: Int,
    url: HttpUrl,
) : IOException("HTTP $status for ${url.destination()}")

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
    val base = builder.build()
    val transport = if (metadata && base.header("Authorization") == null) client else uncached
    repeat(3) { attempt ->
        Thread.sleep((nextRequest - System.nanoTime()).coerceAtLeast(0) / 1_000_000)
        nextRequest = System.nanoTime() + 1_100_000_000L
        val request = base.newBuilder().tag<String>((attempt + 1).toString()).build()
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
            throw HttpStatusException(code, request.url)
        }
        Thread.sleep(2000L shl attempt)
    }
    error("Request attempts exhausted")
}
