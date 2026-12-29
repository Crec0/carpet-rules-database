import dev.crec.generator.ReleaseScanner
import dev.crec.generator.RuleDatabase
import dev.crec.generator.VersionReport
import dev.crec.generator.config.CarpetExtension
import dev.crec.generator.config.PublicationSource
import dev.crec.generator.processor.Rule
import dev.crec.generator.processor.SourceRules
import dev.crec.generator.processor.localize
import dev.crec.generator.processor.parseJavaSources
import dev.crec.generator.processor.parseSourceArchive
import dev.crec.generator.processor.translations
import dev.crec.generator.providers.CompatibilityIndex
import dev.crec.generator.providers.ReleaseAsset
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SourceParserTest {
    private val project =
        CarpetExtension(
            "Test",
            PublicationSource.GITHUB,
            "owner/demo",
            annotations = listOf("Custom"),
            settingsFiles = listOf("demo/OldConfig"),
            sourceFallback = true,
        )

    @Test
    fun readsLegacyAndTranslatedJavaRulesWithoutRunningThem() {
        val files =
            mapOf(
                "demo/OldConfig.java" to
                    """
                    package demo;
                    class OldConfig {
                        static { throw new AssertionError(); }
                        /* @Rule public static boolean removed = true; */
                        @Rule(category = {FEATURE, GROUP}, desc = "Preserve URL case, " + GROUP,
                            extra = {"one, two", "three"}, options = {"a,b", GROUP}, strict = false,
                            validate = Limit.class)
                        public static String name = GROUP;
                        @Custom(categories = "custom", validators = {Translated.class}, conditions = Env.class, strict = false)
                        public static Mode speed = Mode.FAST;
                        @Rule public static boolean enabled;
                        @Rule public static int unknown = calculate();
                        static final String GROUP = "demo";
                        enum Mode { FAST(1), SLOW(2); Mode(int n) {} }
                        static class Limit {
                            String description() { return "At most " + Limits.MAX; }
                        }
                    }
                    """.trimIndent(),
                "demo/Limits.java" to
                    """
                    class Limits { static final int MAX = 42; }
                    class Translated { String description() { return tr("range", 1, 3); } }
                    """.trimIndent(),
            )
        val rules =
            parseJavaSources(
                project,
                files,
                mapOf(
                    "demo.rule.speed.desc" to "Speed",
                    "demo.rule.speed.extra.10" to "ten",
                    "demo.rule.speed.extra.2" to "two",
                    "demo.rule.speed.additional" to "More",
                    "demo.range" to "From %s to %s",
                ),
            )
        assertEquals(listOf("name", "speed", "enabled", "unknown"), rules.map { it.name })
        val (name, speed, enabled, unknown) = rules
        assertEquals("Preserve URL case, demo", name.description)
        assertEquals("demo", name.value)
        assertEquals(listOf("one, two", "three"), name.extras)
        assertEquals(listOf("a,b", "demo"), name.options)
        assertEquals(listOf("feature", "demo"), name.categories)
        assertFalse(name.strict)
        assertEquals(listOf("At most 42"), name.validators)
        assertEquals("Speed", speed.description)
        assertEquals("fast", speed.value)
        assertTrue(speed.strict)
        assertEquals(listOf("fast", "slow"), speed.options)
        assertEquals(listOf("two", "ten"), speed.extras)
        assertEquals(listOf("From 1 to 3", "More"), speed.validators)
        assertEquals(listOf("Env"), speed.conditions)
        assertEquals("false", enabled.value)
        assertNull(unknown.value)
    }

    @Test
    fun primitiveDefaultsAndSharedEnumOptions() {
        val rules =
            parseJavaSources(
                project,
                mapOf(
                    "demo/OldConfig.java" to
                        """
                        class OldConfig {
                            @Rule public static char unset;
                            @Rule public static double factor;
                            @Rule(strict = false) public static Base.Mode mode = Base.Mode.SAFE;
                        }
                        """.trimIndent(),
                ),
                emptyMap(),
                externalEnums = mapOf("example/Base\$Mode" to listOf("safe", "all")),
            )
        assertEquals(listOf("\u0000", "0.0", "safe"), rules.map { it.value })
        assertEquals(listOf("safe", "all"), rules.last().options)
        assertTrue(rules.last().strict)
    }

    @Test
    fun readsBoxedSourceLiteralsWithoutEvaluatingMethods() {
        val rules =
            parseJavaSources(
                project,
                mapOf(
                    "demo/OldConfig.java" to
                        """
                        class OldConfig {
                            @Rule public static Boolean enabled = Boolean.FALSE;
                            @Rule public static Integer limit = Integer.valueOf(123);
                            @Rule public static Long total = 5000000000L;
                            @Rule public static Double unknown = Double.valueOf(System.getProperty("limit"));
                            @Rule public static Boolean unset;
                            @Rule public static int truncated = (int) 1.9;
                            @Rule public static byte wrapped = (byte) 130;
                        }
                        """.trimIndent(),
                ),
                emptyMap(),
            )
        assertEquals(listOf("false", "123", "5000000000", null, null, "1", "-126"), rules.map { it.value })
        assertEquals(
            listOf("boolean", "int", "long", "double", "boolean", "int", "byte"),
            rules.map { it.type },
        )
        assertEquals(listOf("true", "false"), rules.first().options)
    }

    @Test
    fun localizedNotesReplaceAnnotationTextAndRespectNumberedKeys() {
        withTempFile { file ->
            ZipOutputStream(file.outputStream()).use { zip ->
                fun language(
                    code: String,
                    text: String,
                ) {
                    zip.putNextEntry(ZipEntry("assets/demo/lang/$code.json"))
                    zip.write(text.toByteArray())
                }
                language(
                    "en_us",
                    """{
                    "carpet.rule.shifted.extra.1":"First", "carpet.rule.shifted.extra.2":"Second",
                    "carpet.rule.partial.extra.0":"Repeated", "carpet.rule.partial.extra.1":"Repeated"
                }""",
                )
                language(
                    "fr_fr",
                    """{
                    "carpet.rule.hoppers.extra.1":"Deuxième", "carpet.rule.hoppers.extra.0":"Premier",
                    "carpet.rule.combined.extra.0":"Ensemble",
                    "carpet.rule.shifted.extra.1":"Deuxième", "carpet.rule.shifted.extra.0":"Premier",
                    "carpet.rule.partial.extra.1":"Deuxième", "carpet.rule.fallback.desc":"Description"
                }""",
                )
            }

            fun rule(
                name: String,
                vararg lines: String,
            ) = Rule(
                name,
                null,
                "boolean",
                "false",
                true,
                emptyList(),
                emptyList(),
                lines.toList(),
                emptyList(),
                emptyList(),
            )
            val rules =
                listOf(
                    rule("hoppers", "First", "Second"),
                    rule("combined", "First", "Second"),
                    rule("shifted", "First", "Second"),
                    rule("partial", "Repeated", "Repeated"),
                    rule("fallback", "English"),
                )
            val result =
                java.util.zip.ZipFile(file).use { zip ->
                    zip.localize(project, rules, zip.translations(project))
                }
            val notes = result.associate { it.name to it.translations.single().extras }
            assertEquals(listOf("Premier", "Deuxième"), notes["hoppers"])
            assertEquals(listOf("Ensemble"), notes["combined"])
            assertEquals(listOf("Premier", "Deuxième"), notes["shifted"])
            assertEquals(listOf("Repeated", "Deuxième"), notes["partial"])
            assertNull(notes.getValue("fallback"))
            assertEquals(rules.map { it.extras }, result.map { it.extras })
        }
    }

    @Test
    fun sourceArchiveUsesModuleMetadataAndTranslatedNames() {
        withTempFile { file ->
            ZipOutputStream(file.outputStream()).use { zip ->
                fun add(
                    path: String,
                    content: String,
                ) {
                    zip.putNextEntry(ZipEntry("demo-commit/$path"))
                    zip.write(content.toByteArray())
                }
                add("gradle.properties", "minecraft_version=1.21.1")
                add(
                    "src/main/resources/fabric.mod.json",
                    """{"depends":{"minecraft":"${'$'}{minecraft_version}"}}""",
                )
                add(
                    "src/main/resources/assets/demo/lang/en_us.yaml",
                    """
                    root:
                      rule:
                        enabled:
                          name: Enabled
                          desc: Toggle
                          extra: [First, Second]
                    """.trimIndent(),
                )
                add(
                    "src/main/resources/assets/demo/lang/fr_FR.json",
                    """
                    {"root.rule.enabled.desc":"Activer","root.rule.enabled.extra.1":"Deuxième"}
                    """.trimIndent(),
                )
                add(
                    "src/main/java/demo/OldConfig.java",
                    "class OldConfig { @Rule public static boolean enabled; }",
                )
                add("src/test/java/demo/Settings.java", "class Settings { @Rule public static int ignored; }")
            }
            val parsed = parseSourceArchive(project, file, setOf("1.21", "1.21.1", "1.21.10"))
            assertEquals(listOf("1.21.1"), parsed.minecraft)
            val rule = parsed.rules.single()
            assertEquals("Enabled", rule.name)
            assertEquals("Toggle", rule.description)
            assertEquals(listOf("First", "Second"), rule.extras)
            val translation = rule.translations.single()
            assertEquals("fr_FR", translation.language)
            assertEquals("Activer", translation.description)
            assertEquals(listOf("First", "Deuxième"), translation.extras)
        }
    }

    @Test
    fun sourceSkipsUnchangedCommitsAndYieldsToPublishedRules() {
        withTempDirectory { dir ->
            val file = File(dir, "rules.json")
            val rule =
                parseJavaSources(
                    project,
                    mapOf("Settings.java" to "class Settings { @Rule public static int amount = 1; }"),
                    emptyMap(),
                ).single()
            val source = SourceRules(listOf("1.20"), listOf(rule))
            val db = RuleDatabase()

            fun scanner(database: RuleDatabase) =
                ReleaseScanner(
                    database,
                    CompatibilityIndex(File(dir, "index")),
                    VersionReport(File(dir, "report")),
                    1,
                    1,
                )
            scanner(db).updateSource(project, "first") { source }
            assertTrue(db.save(file))
            assertContains(file.readText(), "\"releases\": []")
            val restored = RuleDatabase()
            restored.restore(file)
            scanner(restored).updateSource(project, "first") { error("Unexpected download") }
            assertFalse(restored.save(file))
            scanner(restored).updateSource(project, "second") {
                source.copy(rules = listOf(rule.copy(name = "newRule")))
            }
            assertTrue(restored.save(file))
            assertFalse("amount" in file.readText())
            val release = ReleaseAsset("file.jar", "url", "v1", listOf("1.21"), publicationUrl = "release")
            restored.replace(project.repo, mapOf(release to listOf(rule)))
            assertTrue(restored.save(file))
            assertFalse("source" in file.readText())
            assertFalse("newRule" in file.readText())
            assertTrue(restored.hasPublications(project.repo))
            assertFailsWith<IllegalArgumentException> {
                scanner(restored).updateSource(project, "third") { source }
            }
        }
    }
}
