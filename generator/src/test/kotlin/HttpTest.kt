package dev.crec.generator.providers

import com.sun.net.httpserver.HttpServer
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.io.InterruptedIOException
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class HttpTest {
    @Test
    fun timeoutBeforeHeadersOmitsSensitiveRequestDetails() {
        val lines = mutableListOf<String>()
        val client =
            OkHttpClient
                .Builder()
                .eventListenerFactory { RequestLog(it.request(), lines::add) }
                .addInterceptor { throw InterruptedIOException("timeout") }
                .build()
        val request =
            Request
                .Builder()
                .url("https://user:password@example.org/path?token=secret#fragment")
                .header("Authorization", "Bearer private")
                .tag<String>("2")
                .build()
        val before = RequestLog.timeoutCount
        assertFailsWith<InterruptedIOException> { client.newCall(request).execute() }
        assertEquals(before + 1, RequestLog.timeoutCount)
        assertEquals(2, lines.size)
        assertEquals("[http] start GET example.org/path attempt=2", lines.first())
        assertContains(lines.last(), "[http] timeout GET example.org/path attempt=2 status=-")
        assertEquals("HTTP 404 for example.org/path", HttpStatusException(404, request.url).message)
    }

    @Test
    fun bodyTimeoutFinishesOnceWithResponseStatus() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val release = CountDownLatch(1)
        server.createContext("/") { exchange ->
            exchange.use {
                it.sendResponseHeaders(200, 2)
                it.responseBody.write(1)
                it.responseBody.flush()
                release.await(10, TimeUnit.SECONDS)
            }
        }
        server.start()
        try {
            val lines = mutableListOf<String>()
            val client =
                OkHttpClient
                    .Builder()
                    .eventListenerFactory { RequestLog(it.request(), lines::add) }
                    .readTimeout(1, TimeUnit.SECONDS)
                    .build()
            val request = Request.Builder().url("http://127.0.0.1:${server.address.port}/jar").build()
            val before = RequestLog.timeoutCount
            client.newCall(request).execute().use {
                assertEquals(1, lines.size)
                assertFailsWith<SocketTimeoutException> { it.body.bytes() }
            }
            assertEquals(before + 1, RequestLog.timeoutCount)
            assertEquals(2, lines.size)
            assertContains(lines.last(), "[http] timeout GET 127.0.0.1/jar attempt=1 status=200 cache=false")
            assertContains(lines.last(), Regex("elapsed=[0-9]+ms"))
        } finally {
            release.countDown()
            server.stop(0)
        }
    }

    @Test
    fun throttleStopsFurtherRequestsToHost() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val hits = AtomicInteger()
        server.createContext("/") { exchange ->
            hits.incrementAndGet()
            exchange.responseHeaders.add("Retry-After", "120")
            exchange.sendResponseHeaders(429, -1)
            exchange.close()
        }
        server.start()
        try {
            val url = "http://127.0.0.1:${server.address.port}/"
            assertFailsWith<IOException> { request(url) }
            assertFailsWith<IllegalStateException> { request(url) }
            assertEquals(1, hits.get())
        } finally {
            server.stop(0)
        }
    }
}
