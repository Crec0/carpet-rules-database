import dev.crec.generator.RuleDatabase
import dev.crec.generator.VersionReport
import dev.crec.generator.moshi
import dev.crec.generator.providers.ReleaseAsset
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PublishedDataTest {
    @Test
    fun publishedGamesPointAtOnePageAndNeedNoRescan() {
        val output = File("../data/parsed_data.json")
        val state = File("../data/versions.json")
        val adapter = moshi.adapter(Any::class.java)
        val claims = mutableMapOf<Pair<String, String>, Pair<String, String>>()
        val dates = mutableMapOf<Pair<String, String>, String>()
        for (row in adapter.fromJson(output.readText()) as List<*>) {
            val rule = row as Map<*, *>
            assertFalse("branches" in rule)
            val repo = rule["repo"] as String
            val source = rule["source"] as? Map<*, *>
            if (source != null) {
                assertTrue((rule["releases"] as List<*>).isEmpty())
                assertTrue((source["url"] as String).endsWith("/" + source["revision"]))
                assertEquals(setOf("url", "revision", "minecraft"), source.keys.toSet())
            }
            for (entry in rule["releases"] as List<*>) {
                val link = entry as Map<*, *>
                assertEquals(setOf("minecraft", "url", "version", "published"), link.keys.toSet())
                val published = link["published"] as String
                java.time.Instant.parse(published)
                val url = link["url"] as String
                assertTrue(url.startsWith("https://") && "/download/" !in url && !url.endsWith(".jar"))
                for (game in link["minecraft"] as List<*>) {
                    val publication = url to (link["version"] as String)
                    val prior = claims.put(repo to game as String, publication)
                    dates[repo to game] = published
                    if (prior != null) assertEquals(prior, publication)
                }
            }
        }
        assertTrue(claims.isNotEmpty(), "Expected published game versions")
        val db = RuleDatabase().also { it.restore(output) }
        val report = VersionReport(state)
        for ((repo, games) in adapter.fromJson(state.readText()) as Map<*, *>) {
            for ((game, item) in games as Map<*, *>) {
                if (game == "source") {
                    val reference = assertNotNull(db.source(repo as String))
                    assertEquals(reference.revision, (item as Map<*, *>)["revision"])
                    assertEquals(reference.minecraft, item["minecraft"])
                    continue
                }
                if (item !is Map<*, *>) continue
                if (item["status"] == "pending" || item["status"] == "failed") {
                    claims.remove(repo as String to game as String)
                    continue
                }
                if (item["parsed"] != true) continue
                val asset =
                    ReleaseAsset(
                        "renamed.jar",
                        "",
                        item["selected"] as String,
                        listOf(game as String),
                        item["published"] as String,
                        item["id"] as String,
                        item["url"] as String,
                        item["revision"] as String,
                    )
                assertEquals(asset.publicationUrl to asset.version, claims.remove(repo as String to game))
                assertEquals(asset.published, dates[repo to game])
                assertFalse(report.needsScan(repo, asset, db), "$repo $game")
            }
        }
        assertTrue(claims.isEmpty(), "Missing parsed records for ${claims.keys}")
    }
}
