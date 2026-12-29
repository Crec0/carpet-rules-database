import dev.crec.generator.Publication
import dev.crec.generator.RuleDatabase
import dev.crec.generator.SourceReference
import dev.crec.generator.moshi
import dev.crec.generator.processor.Rule
import dev.crec.generator.processor.RuleTranslation
import dev.crec.generator.processor.interpolate
import dev.crec.generator.providers.ReleaseAsset
import dev.crec.generator.providers.compatible
import dev.crec.generator.providers.latest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReleaseTest {
    private val old = ReleaseAsset("old.jar", "old", "1", listOf("1.20", "1.21"), "2025-01-01T00:00:00Z", "a")
    private val new =
        ReleaseAsset("new.jar", "new", "2", listOf("1.21", "25w01a"), "2026-01-01T00:00:00Z", "b")
    private val games = setOf("1.20", "1.21")
    private val rule =
        Rule(
            "example",
            "desc",
            "int",
            "1",
            true,
            emptyList(),
            emptyList(),
            emptyList(),
            emptyList(),
            emptyList(),
        )

    @Test
    fun catalogRemovalPrunesPublishedAndSourceRulesOnResume() {
        withTempFile { file ->
            val publication = Publication(listOf("1.21"), "release/a", "2")
            val source = SourceReference("tree/a", "a", listOf("1.21"))
            val original = RuleDatabase()
            original.add("kept", rule, publication)
            original.add("removed", rule, publication)
            original.replaceSource("unpublished", source, listOf(rule))
            original.save(file)

            val resumed = RuleDatabase()
            resumed.restore(file)
            assertEquals(2, resumed.retainRepositories(setOf("kept")))
            assertNull(resumed.source("unpublished"))
            assertTrue(resumed.save(file))

            val saved = RuleDatabase()
            saved.restore(file)
            assertTrue(saved.hasGame("kept", "1.21"))
            assertEquals(0, saved.retainRepositories(setOf("kept")))
            assertFalse(saved.save(file))
        }
    }

    @Test
    fun addingAReleaseChangesOnlyOneLineAndKeepsVersionOrder() {
        withTempFile { file ->
            val db = RuleDatabase()
            db.add("demo", rule, Publication(listOf("1.21"), "release/a", "2"))
            db.save(file)
            val before = file.readLines()
            db.add("demo", rule, Publication(listOf("1.20"), "release/z", "1"))
            db.save(file)
            val after = file.readLines()
            val added = after.indexOfFirst { "release/z" in it }
            assertTrue(added > 0)
            assertTrue("release/a" in after[added + 1])
            assertEquals(before, after.filterIndexed { index, _ -> index != added })
        }
    }

    @Test
    fun restoreNormalizesBoxedAndNestedTypesWithoutMergingDifferentDefinitions() {
        withTempFile { file ->
            val mode = rule.copy(type = "Mode", value = "client", options = listOf("client", "server"))
            val previous =
                listOf(
                    rule,
                    rule.copy(type = "Integer"),
                    rule.copy(value = "2"),
                    mode.copy(type = "OldSettings\$Mode"),
                    mode.copy(type = "Mod\$NewSettings\$Mode"),
                )
            val adapter = moshi.adapter(Rule::class.java).serializeNulls()
            val json = moshi.adapter(Any::class.java).serializeNulls()

            fun publication(i: Int) = Publication(listOf("1.$i"), "release/$i", "$i")
            val rows =
                previous.mapIndexed { i, definition ->
                    val fields = adapter.toJsonValue(definition) as Map<*, *>
                    fields + mapOf("repo" to "demo", "releases" to listOf(publication(i)))
                }
            file.writeText(json.toJson(rows))
            val db = RuleDatabase().also { it.restore(file) }
            assertTrue(db.save(file))
            db.add("demo", mode.copy(type = "Settings\$Mode"), publication(5))
            db.add("demo", mode.copy(value = "server"), publication(6))
            db.add("demo", mode.copy(options = mode.options + "auto"), publication(7))
            db.save(file)
            val restored = (json.fromJson(file.readText()) as List<*>).map { it as Map<*, *> }
            val counts =
                restored
                    .groupBy { it["type"] as String }
                    .mapValues { (_, definitions) ->
                        definitions.map { (it["releases"] as List<*>).size }.sorted()
                    }
            assertEquals(mapOf("int" to listOf(1, 2), "Mode" to listOf(1, 1, 3)), counts)
            assertFalse(RuleDatabase().also { it.restore(file) }.save(file))
        }
    }

    @Test
    fun stableSelectionUsesPublicationTimeAndSplitsCompatibility() {
        val preview = new.copy(version = "3-beta.1", published = "2026-02-01T00:00:00Z")
        assertEquals(
            listOf(new.copy(minecraft = listOf("1.21")), old.copy(minecraft = listOf("1.20"))),
            latest(listOf(old, preview, new), games),
        )
        assertEquals(listOf("1.20"), compatible(listOf(">=1.20 <1.21"), games))
        assertEquals(listOf("1.21"), compatible(listOf("1.21.x"), games))
    }

    @Test
    fun replacingOneGameDropsRemovedRulesAndPreservesOtherGames() {
        val db = RuleDatabase()
        val prior = old.copy(publicationUrl = "https://example.org/old")
        val replacement = new.copy(publicationUrl = "https://example.org/new", minecraft = listOf("1.21"))
        db.replace("demo", mapOf(prior to listOf(rule)))
        db.replace("demo", mapOf(replacement to listOf(rule.copy(name = "other"))))
        assertTrue(db.has("demo", replacement))
        assertTrue(db.has("demo", prior.copy(minecraft = listOf("1.20"))))
        assertFalse(db.has("demo", prior))
        withTempFile { file ->
            db.save(file)
            val restored = RuleDatabase()
            restored.restore(file)
            assertFalse(restored.save(file))
            restored.replace(
                "demo",
                mapOf(replacement.copy(minecraft = games.toList()) to listOf(rule.copy(name = "other"))),
            )
            restored.save(file)
            assertFalse("\"example\"" in file.readText())
        }
    }

    @Test
    fun languageCommentsCanRepeat() {
        val result =
            dev.crec.generator.processor.readTranslations(
                """{"// note":"first", "rule.demo.desc":"Demo", "// note":"second"}""",
            )
        assertEquals("Demo", result["rule.demo.desc"])
    }

    @Test
    fun changingTranslationKeepsOneRuleAndOnlyUpdatesTheAffectedGames() {
        withTempFile { file ->
            val original = old.copy(publicationUrl = "https://example.org/old")
            val replacement = new.copy(publicationUrl = "https://example.org/new", minecraft = listOf("1.21"))

            fun translated(text: String) =
                rule.copy(translations = listOf(RuleTranslation("fr_FR", description = text)))
            val db = RuleDatabase()
            db.replace("demo", mapOf(original to listOf(translated("Avant"))))
            db.save(file)
            val restored = RuleDatabase().also { it.restore(file) }
            restored.replace("demo", mapOf(replacement to listOf(translated("Après"))))
            restored.save(file)
            val saved = (moshi.adapter(Any::class.java).fromJson(file.readText()) as List<*>).single()
            val parsed = moshi.adapter(Rule::class.java).fromJsonValue(saved)!!
            assertEquals(
                mapOf("Avant" to listOf("1.20"), "Après" to listOf("1.21")),
                parsed.translations.associate { requireNotNull(it.description) to it.minecraft },
            )
        }
    }

    @Test
    fun validatorPlaceholdersUseDeclaredOrder() {
        assertEquals("3 / 1 / 2", interpolate("%3\$s / %1\$d / %2\$s", listOf(1, 2, 3)))
        assertEquals("a b", interpolate("%s %s", listOf("a", "b")))
        assertNull(interpolate("%2\$s", listOf(1)))
    }
}
