import dev.crec.generator.VersionReport
import dev.crec.generator.moshi
import dev.crec.generator.providers.CompatibilityIndex
import dev.crec.generator.providers.CompatibilityIndex.Scan
import dev.crec.generator.providers.ReleaseAsset
import dev.crec.generator.providers.TemporaryJars
import dev.crec.generator.providers.cacheKey
import dev.crec.generator.pruneCaches
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class CacheCleanupTest {
    private val adapter = moshi.adapter(Array<Scan>::class.java)

    @Test
    fun partialAndFailedRunsKeepUnmatchedLegacyScansUntilFullSuccess() {
        withTempDirectory { dir ->
            val scans = dir.resolve("scans.json")
            val versions = dir.resolve("versions.json")
            val repos = setOf("owner/selected", "owner/other")
            val kept = Scan("known", listOf("1.20"), "owner/other")
            val legacy = Scan("legacy", listOf("1.21"))
            val removed = Scan("removed", emptyList(), "owner/removed")
            scans.writeText(adapter.toJson(arrayOf(kept, legacy, removed)))
            versions.writeText("""{"owner/selected":{},"owner/other":{"old":true},"owner/removed":{}}""")

            fun run(
                requested: String?,
                failures: Int,
                expected: List<Scan>,
            ) {
                val index = CompatibilityIndex(scans)
                val report = VersionReport(versions)
                pruneCaches(repos, requested, failures, index, report)
                index.save()
                report.save()
                assertEquals(expected, adapter.fromJson(scans.readText())!!.toList())
                val rows = moshi.adapter(Any::class.java).fromJson(versions.readText()) as Map<*, *>
                assertEquals(repos, rows.keys)
                assertEquals(mapOf("old" to true), rows["owner/other"])
            }

            run("owner/selected", 0, listOf(kept, legacy))
            run(null, 1, listOf(kept, legacy))
            run(null, 0, listOf(kept))
            val index = CompatibilityIndex(scans)
            val report = VersionReport(versions)
            pruneCaches(repos, null, 0, index, report)
            assertFalse(index.save())
            assertFalse(report.save())
        }
    }

    @Test
    fun zeroBudgetAdoptsAllListedLegacyAssetsWithoutDownloads() {
        withTempDirectory { dir ->
            val file = dir.resolve("scans.json")
            val repo = "owner/mod"
            val host = "https://github.com/owner/mod"
            val stable =
                ReleaseAsset(
                    "mod.jar",
                    "url",
                    "1",
                    published = "2026-01-01T00:00:00Z",
                    publicationUrl = "$host/releases/tag/1",
                    id = "old",
                    revision = "updated",
                )
            val preview = stable.copy(version = "beta", id = "preview")
            val unseen = stable.copy(id = "new", published = "2026-02-01T00:00:00Z")
            val cached =
                listOf("old", "preview").map { Scan("$host#$it:updated".cacheKey(), listOf("1.20")) }
            file.writeText(adapter.toJson(cached.toTypedArray()))
            val index = CompatibilityIndex(file)
            TemporaryJars { _, _ -> error("Unexpected download") }.use { jars ->
                val result = index.resolve(repo, listOf(unseen, stable, preview), 0, setOf("1.20"), jars)
                assertEquals(listOf(stable.copy(minecraft = listOf("1.20"))), result)
            }
            assertEquals(0, index.retainRepositories(setOf(repo), dropOwnerless = true))
            index.save()
            assertEquals(cached.map { it.copy(repo = repo) }, adapter.fromJson(file.readText())!!.toList())
            assertEquals(2, CompatibilityIndex(file).retainRepositories(emptySet(), dropOwnerless = false))
        }
    }
}
