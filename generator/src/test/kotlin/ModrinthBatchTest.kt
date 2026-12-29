import com.sun.net.httpserver.HttpServer
import dev.crec.generator.providers.ModrinthBatch
import java.net.InetSocketAddress
import kotlin.test.Test
import kotlin.test.assertEquals

class ModrinthBatchTest {
    private fun version(
        project: String,
        hash: String,
    ) = """
        {
          "project_id":"$project", "id":"${project}1", "version_number":"1",
          "version_type":"release", "date_published":"2026-01-01T00:00:00Z",
          "game_versions":["1.21"],
          "files":[{"filename":"$project.jar","url":"https://example.org/$project.jar",
                    "primary":true,"hashes":{"sha512":"$hash"}}]
        }
        """.trimIndent()

    @Test
    fun reusesCompleteListsAndRefreshesEditedReleases() {
        withTempDirectory { dir ->
            val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            val requests = mutableListOf<String>()
            var updated = "first"
            server.createContext("/") { exchange ->
                exchange.use {
                    val path = it.requestURI.path
                    requests.add(path)
                    val response =
                        when (path) {
                            "/projects" -> {
                                """
                                [
                                  {"id":"a","slug":"alpha","updated":"$updated","versions":["a1"]},
                                  {"id":"b","slug":"bravo","updated":"first","versions":["b1"]}
                                ]
                                """.trimIndent()
                            }

                            "/versions" -> {
                                "[${version("a", updated)}]"
                            }

                            "/project/b/version" -> {
                                "[${version("b", "other")}]"
                            }

                            else -> {
                                error(path)
                            }
                        }
                    val bytes = response.toByteArray()
                    it.responseHeaders.add("Cache-Control", "no-store")
                    it.sendResponseHeaders(200, bytes.size.toLong())
                    it.responseBody.write(bytes)
                }
            }
            server.start()
            try {
                fun scan(
                    day: Long,
                    vararg expected: String,
                ) {
                    requests.clear()
                    val batch = ModrinthBatch(dir, "http://127.0.0.1:${server.address.port}", day)
                    batch.prepare(listOf("alpha", "b"))
                    assertEquals(updated, batch.releases("alpha").single().revision)
                    assertEquals("other", batch.releases("b").single().revision)
                    assertEquals(expected.toList(), requests)
                }

                scan(1, "/projects", "/versions", "/project/b/version")
                scan(2, "/projects")
                updated = "edited"
                scan(3, "/projects", "/versions")
                scan(8, "/projects", "/versions", "/project/b/version")
            } finally {
                server.stop(0)
            }
        }
    }
}
