import dev.crec.generator.Publication
import dev.crec.generator.RuleDatabase
import dev.crec.generator.processor.Rule
import dev.crec.generator.processor.RuleTranslation
import dev.crec.generator.processor.interpolate
import dev.crec.generator.providers.*
import dev.crec.generator.publication
import kotlin.io.path.createTempFile
import kotlin.test.*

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
    fun mergesRenamedEnumOwnersOnlyWhenRuleDetailsMatch() {
        val file = createTempFile().toFile()
        try {
            val mode = rule.copy(type = "Mode", value = "client", options = listOf("client", "server"))
            val before = RuleDatabase()
            before.add(
                "demo",
                mode.copy(type = "oldType"),
                old.copy(minecraft = listOf("1.20")).publication(),
            )
            before.add(
                "demo",
                mode.copy(type = "newType"),
                new.copy(minecraft = listOf("1.21")).publication(),
            )
            before.save(file)
            // Simulate the stored names from before normalization.
            file.writeText(
                file
                    .readText()
                    .replace("oldType", "OldSettings\$Mode")
                    .replace("newType", "Mod\$NewSettings\$Mode")
            )
            val db = RuleDatabase().also { it.restore(file) }
            assertTrue(db.save(file))
            val current = mode.copy(type = "Settings\$Mode")
            db.add("demo", current, Publication(listOf("1.22"), "third", "3"))
            db.add("demo", current.copy(value = "server"), Publication(listOf("1.23"), "fourth", "4"))
            db.add(
                "demo",
                current.copy(options = mode.options + "auto"),
                Publication(listOf("1.24"), "fifth", "5"),
            )
            db.save(file)
            val rows = dev.crec.generator.moshi.adapter(Any::class.java).fromJson(file.readText()) as List<*>
            assertEquals(3, rows.size)
            val releases = rows.map { row ->
                val item = row as Map<*, *>
                assertEquals("Mode", item["type"])
                item["releases"] as List<*>
            }
            assertEquals(listOf(1, 1, 3), releases.map { it.size }.sorted())
            assertFalse(RuleDatabase().also { it.restore(file) }.save(file))
        } finally {
            file.delete()
        }
    }

    @Test
    fun resumeMergesBoxedAndPrimitiveReleasesWithoutLosingDifferentDefaults() {
        val file = createTempFile().toFile()
        try {
            val before = RuleDatabase()
            before.add("demo", rule, old.copy(minecraft = listOf("1.20")).publication())
            before.add("demo", rule.copy(type = "legacy"), new.copy(minecraft = listOf("1.21")).publication())
            before.add("demo", rule.copy(value = "2"), new.copy(minecraft = listOf("1.22")).publication())
            before.save(file)
            file.writeText(file.readText().replace("\"legacy\"", "\"Integer\""))
            val restored = RuleDatabase().also { it.restore(file) }
            assertTrue(restored.save(file))
            val rows = dev.crec.generator.moshi.adapter(Any::class.java).fromJson(file.readText()) as List<*>
            assertEquals(2, rows.size)
            val merged = rows.map { it as Map<*, *> }.single { it["value"] == "1" }
            assertEquals("int", merged["type"])
            assertEquals(2, (merged["releases"] as List<*>).size)
            assertFalse(RuleDatabase().also { it.restore(file) }.save(file))
        } finally {
            file.delete()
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
        val file = createTempFile().toFile()
        try {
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
        } finally {
            file.delete()
        }
    }

    @Test
    fun languageCommentsCanRepeat() {
        val result =
            dev.crec.generator.processor.readTranslations(
                """{"// note":"first", "rule.demo.desc":"Demo", "// note":"second"}"""
            )
        assertEquals("Demo", result["rule.demo.desc"])
    }

    @Test
    fun changingTranslationKeepsOneRuleAndOnlyUpdatesTheAffectedGames() {
        val file = createTempFile().toFile()
        try {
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
            val saved =
                (dev.crec.generator.moshi.adapter(Any::class.java).fromJson(file.readText()) as List<*>)
                    .single()
            val parsed = dev.crec.generator.moshi.adapter(Rule::class.java).fromJsonValue(saved)!!
            assertEquals(
                mapOf("Avant" to listOf("1.20"), "Après" to listOf("1.21")),
                parsed.translations.associate { requireNotNull(it.description) to it.minecraft },
            )
        } finally {
            file.delete()
        }
    }

    @Test
    fun validatorPlaceholdersUseDeclaredOrder() {
        assertEquals("3 / 1 / 2", interpolate("%3\$s / %1\$d / %2\$s", listOf(1, 2, 3)))
        assertEquals("a b", interpolate("%s %s", listOf("a", "b")))
        assertNull(interpolate("%2\$s", listOf(1)))
    }
}
