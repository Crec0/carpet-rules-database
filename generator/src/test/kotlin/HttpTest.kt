package dev.crec.generator.providers

import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class HttpTest {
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
