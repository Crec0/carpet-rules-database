import dev.crec.generator.ReleaseScanner
import dev.crec.generator.RuleDatabase
import dev.crec.generator.VersionReport
import dev.crec.generator.config.Catalog
import dev.crec.generator.config.PublicationSource
import dev.crec.generator.providers.CompatibilityIndex
import dev.crec.generator.providers.GitRepository
import dev.crec.generator.providers.ReleaseAsset
import dev.crec.generator.providers.TemporaryJars
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DatabaseTest {
    private val config =
        """
        [[carpet-extension]]
        display-name = "Example"
        repository = "owner/example"
        jar-publisher = "modrinth"
        project-id = "example"
        """.trimIndent()

    @Test
    fun validatesCatalogAndKeepsHistoricPaths() {
        val projects = Catalog.load("../data/repos.toml")
        assertEquals("gnembon/fabric-carpet", projects.first().repo)
        assertEquals(projects.first(), projects.single { it.isBaseMod })
        assertEquals(PublicationSource.MODRINTH, Catalog.parse(config).single().source)
        val curse = config.replace("modrinth", "curseforge").replace("= \"example\"", "= \"238222\"")
        assertEquals("238222", Catalog.parse(curse).single().projectId)
        assertFailsWith<IllegalArgumentException> { Catalog.parse("$curse\nslug = 'example'") }
        assertEquals(
            listOf("Custom"),
            Catalog.parse("$config\nrule-annotation-overrides = ['Custom']").single().annotations,
        )
        assertTrue(
            projects
                .single { it.repo == "fxmorin/carpet-fixes" }
                .settingsFiles
                .containsAll(listOf("carpetfixes/CFSettings", "carpetfixes/CarpetFixesSettings")),
        )
        for (
        bad in
        listOf(
            "branches = []",
            "parser = 'invalid'",
            "settings-files = [3]",
            "settings-files = ['../bad']",
            "lang-file-path = '/abc.txt'",
            "lang-file-path = 'json'",
            "source-fallback = true",
            "source-fallback = 'yes'",
            "repository-host = 'modrinth'",
            "rules-root = 'a..b'",
            "layout = []",
            "layouts = []",
            "settingsFiles = ['Example']",
            "rules-annotation-overrides = ['Example']",
            "lang-file-paths = ['en_us.json']",
        )
        ) {
            assertFailsWith<IllegalArgumentException>(bad) { Catalog.parse("$config\n$bad") }
        }
        assertFailsWith<IllegalArgumentException> { Catalog.parse("$config\n$config") }
        assertFailsWith<IllegalArgumentException> { Catalog.parse(config.substringBefore("project-id")) }
    }

    @Test
    fun sourceHostsAreIndependentOfPublicationProviders() {
        val gitlab =
            Catalog
                .parse(
                    config.replace("owner/example", "owner/group/example") +
                        "\nrepository-host = 'gitlab'\nsource-fallback = true",
                ).single()
        assertEquals(PublicationSource.MODRINTH, gitlab.source)
        assertEquals("example", gitlab.projectId)
        assertTrue(gitlab.sourceFallback)
        val git = GitRepository(gitlab)
        assertEquals(
            "https://gitlab.com/api/v4/projects/owner%2Fgroup%2Fexample/repository/commits?per_page=1",
            git.commits,
        )
        assertEquals("https://gitlab.com/owner/group/example/-/tree/abc", git.tree("abc"))
        assertEquals("${git.api}/repository/archive.zip?sha=abc", git.archive("abc"))
        val direct =
            config.substringBefore("project-id").replace("modrinth", "codeberg") + "source-fallback = true"
        val codeberg = GitRepository(Catalog.parse(direct).single())
        assertEquals(
            "https://codeberg.org/api/v1/repos/owner/example/archive/abc.zip",
            codeberg.archive("abc"),
        )
        assertEquals("https://codeberg.org/owner/example/src/commit/abc", codeberg.tree("abc"))
        val split = Catalog.parse("$direct\nproject-id = 'owner/releases'").single()
        assertEquals("https://codeberg.org/owner/example/src/commit/abc", GitRepository(split).tree("abc"))
        assertEquals(
            "https://codeberg.org/api/v1/repos/owner/releases",
            GitRepository(split, split.projectId).api,
        )
        assertFailsWith<IllegalArgumentException> { Catalog.parse("$direct\nrepository-host = 'github'") }
        assertFailsWith<IllegalArgumentException> {
            Catalog.parse(direct.replace("owner/example", "owner/../example"))
        }
    }

    @Test
    fun readsCarpetFirstAndRequiresExplicitSources() {
        val base = config.replace("[[carpet-extension]]", "[carpet]").replace("example", "base")
        val projects = Catalog.parse("$config\n$base")
        assertEquals(listOf("owner/base", "owner/example"), projects.map { it.repo })
        assertTrue(projects.first().isBaseMod)
        assertFalse(projects.last().isBaseMod)
        for (entry in listOf(config, base)) {
            val missing = entry.lines().filterNot { it.startsWith("jar-publisher") }.joinToString("\n")
            assertContains(
                assertFailsWith<IllegalArgumentException> { Catalog.parse(missing) }.message!!,
                "Missing jar-publisher",
            )
            assertFailsWith<IllegalArgumentException> { Catalog.parse(entry.replace("modrinth", "other")) }
            assertFailsWith<IllegalArgumentException> { Catalog.parse("$entry\nvalidator-library = true") }
        }
        assertFailsWith<IllegalArgumentException> { Catalog.parse(base.replace("[carpet]", "[[carpet]]")) }
        assertFailsWith<IllegalArgumentException> { Catalog.parse("$base\n$base") }
        assertFailsWith<IllegalArgumentException> {
            Catalog.parse("$config\n${base.replace("owner/base", "owner/example")}")
        }
        assertFailsWith<IllegalArgumentException> {
            Catalog.parse("$config\n${base.replace("= \"base\"", "= \"example\"")}")
        }
    }

    @Test
    fun unchangedReleaseDoesNotDownloadOrRewriteAndChangedContentIsRescanned() {
        withTempDirectory { dir ->
            val db = RuleDatabase()
            val file = File(dir, "rules.json")
            val state = File(dir, "versions.json")
            val project =
                Catalog
                    .parse(
                        config +
                            """

                parser = "rulefactory"
                settings-files = ["FactorySettings"]
            """,
                    ).single()
            val asset =
                ReleaseAsset(
                    "mod.jar",
                    "https://example.org/download",
                    "1.0",
                    listOf("1.21"),
                    "2026-01-01T00:00:00Z",
                    "42",
                    "https://example.org/release/42",
                )
            var downloads = 0
            var temp: File? = null

            fun scan(
                database: RuleDatabase,
                release: ReleaseAsset,
            ) {
                val report = VersionReport(state)
                val scanner = ReleaseScanner(database, CompatibilityIndex(File(dir, "scans")), report, 1, 1)
                try {
                    TemporaryJars { _, target ->
                        downloads++
                        temp = target
                        ZipOutputStream(target.outputStream()).use { zip ->
                            if (release.revision == "broken") error("Download failed")
                            if (release.revision == "empty") return@use
                            zip.putNextEntry(ZipEntry("FactorySettings.class"))
                            javaClass.getResourceAsStream("/FactorySettings.class")!!.use { it.copyTo(zip) }
                        }
                    }.use { scanner.update(project, listOf(release), it) }
                } finally {
                    assertFalse(temp!!.exists())
                    report.save()
                }
            }
            scan(db, asset)
            assertTrue(db.save(file))
            val text = file.readText()
            assertContains(text, asset.publicationUrl)
            assertContains(text, asset.published)
            for (key in listOf("branches", "file", "download")) assertFalse(key in text)
            val next = RuleDatabase()
            file.writeText(text.replace(",\"published\":\"${asset.published}\"", ""))
            next.restore(file)
            scan(next, asset)
            assertTrue(next.save(file))
            assertEquals(text, file.readText())
            scan(next, asset.copy(file = "renamed.jar"))
            assertFalse(next.save(file))
            assertEquals(1, downloads)
            scan(next, asset.copy(revision = "updated"))
            assertEquals(2, downloads)
            assertFalse(next.save(file))
            for (revision in listOf("empty", "broken")) {
                val bad = asset.copy(revision = revision)
                assertFailsWith<IllegalStateException> { scan(next, bad) }
                assertTrue(next.has(project.repo, asset))
                assertTrue(VersionReport(state).needsScan(project.repo, bad, next))
                assertFalse(next.save(file))
            }
        }
    }
}
