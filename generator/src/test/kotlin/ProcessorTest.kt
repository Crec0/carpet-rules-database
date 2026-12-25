import dev.crec.generator.config.CarpetExtension
import dev.crec.generator.config.PublicationSource
import dev.crec.generator.processor.parseJar
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempFile
import kotlin.test.*

class ProcessorTest {
    @Test
    fun resolvesReferencedEnumsFromTheBaseMod() {
        val ext = CarpetExtension("Test", PublicationSource.MODRINTH, projectId = "test")
        val file = createTempFile().toFile()
        try {
            ZipOutputStream(file.outputStream()).use { zip ->
                zip.putNextEntry(ZipEntry("FixtureSettings.class"))
                javaClass.getResourceAsStream("/FixtureSettings.class")!!.use { it.copyTo(zip) }
            }
            val constants = listOf("off", "fast_mode", "slow")
            val parsed = parseJar(ext, file, externalEnums = mapOf("FixtureSettings\$Mode" to constants))
            val mode = parsed.rules.single { it.name == "mode" }
            assertEquals(constants, mode.options)
            assertEquals("fast_mode", mode.value)
            assertTrue(mode.strict)
        } finally {
            file.delete()
        }
    }

    @Test
    fun readWithoutLoadingClasses() {
        val ext =
            CarpetExtension("Test", PublicationSource.MODRINTH, projectId = "test", rulesRoot = "demo.rule")
        val file = createTempFile().toFile()
        try {
            ZipOutputStream(file.outputStream()).use { zip ->
                zip.putNextEntry(ZipEntry("FixtureSettings.class"))
                javaClass.getResourceAsStream("/FixtureSettings.class")!!.use { it.copyTo(zip) }
                for (type in listOf("Positive", "Allowed", "Threshold", "Mode")) {
                    val validator = "FixtureSettings\$$type.class"
                    zip.putNextEntry(ZipEntry(validator))
                    javaClass.getResourceAsStream("/$validator")!!.use { it.copyTo(zip) }
                }
                zip.putNextEntry(ZipEntry("assets/demo/lang/en_us.yml"))
                zip.write(
                    "custom.range: Between %1\$s and %2\$s\ndemo:\n  rule:\n    amount:\n      desc: Count\n      extra: [one, two]"
                        .toByteArray()
                )
            }
            val rules = parseJar(ext, file).rules
            val (enabled, amount, dynamic) = rules
            val boxed = rules.single { it.name == "boxed" }
            assertEquals(
                listOf("boolean", "byte", "short", "int", "long", "float", "double", "char"),
                listOf("boxed", "small", "medium", "limit", "large", "ratio", "distance", "letter").map {
                    field ->
                    rules.single { it.name == field }.type
                },
            )
            assertEquals("false", boxed.value)
            assertEquals(listOf("true", "false"), boxed.options)
            assertEquals("true", rules.single { it.name == "constant" }.value)
            assertEquals("36000", rules.single { it.name == "limit" }.value)
            assertNull(rules.single { it.name == "computed" }.value)
            assertNull(rules.single { it.name == "unknown" }.value)
            val fields = rules.associateBy { it.name }
            for ((suffix, expected) in
                mapOf(
                    "" to "false",
                    "Byte" to "0",
                    "Short" to "0",
                    "Int" to "0",
                    "Long" to "0",
                    "Float" to "0.0",
                    "Double" to "0.0",
                    "Char" to "\u0000",
                )) {
                assertEquals(expected, fields.getValue("implicit$suffix").value, suffix)
            }
            assertNull(fields.getValue("unassignedWrapper").value)
            assertNull(fields.getValue("calculated").value)
            assertEquals("13", fields.getValue("constantNumber").value)
            assertEquals("fast_mode", fields.getValue("mode").value)
            assertEquals("Mode", fields.getValue("mode").type)
            assertEquals(listOf("off", "fast_mode", "slow"), fields.getValue("mode").options)
            assertEquals(listOf("off", "fast_mode", "slow"), fields.getValue("lenient").options)
            assertTrue(fields.getValue("lenient").strict)
            for ((name, expected) in
                mapOf(
                    "small" to "-8",
                    "medium" to "512",
                    "large" to "5000000000",
                    "ratio" to "1.25",
                    "distance" to "-2.75",
                    "letter" to "A",
                )) {
                assertEquals(expected, rules.single { it.name == name }.value, name)
            }
            assertEquals(listOf("Must be positive"), enabled.validators)
            assertEquals("Legacy", enabled.description)
            assertEquals("true", enabled.value)
            assertEquals(listOf("creative"), enabled.categories)
            assertEquals(listOf("Between 4 and 80"), amount.validators)
            assertEquals("42", amount.value)
            assertEquals("Count", amount.description)
            assertEquals(listOf("one", "two"), amount.extras)
            assertFalse(amount.strict)
            assertNull(dynamic.value)
        } finally {
            file.delete()
        }
    }
}
