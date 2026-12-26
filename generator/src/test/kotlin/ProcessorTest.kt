import dev.crec.generator.config.CarpetExtension
import dev.crec.generator.config.PublicationSource
import dev.crec.generator.processor.parseJar
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProcessorTest {
    @Test
    fun resolvesReferencedEnumsFromTheBaseMod() {
        val ext = CarpetExtension("Test", PublicationSource.MODRINTH, projectId = "test")
        withTempFile { file ->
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
        }
    }

    @Test
    fun readWithoutLoadingClasses() {
        val ext =
            CarpetExtension("Test", PublicationSource.MODRINTH, projectId = "test", rulesRoot = "demo.rule")
        withTempFile { file ->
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
                    "custom.range: Between %1\$s and %2\$s\ndemo:\n  rule:\n    amount:\n      desc: Count\n      extra: [one, two]\n      additional: [Check]"
                        .toByteArray(),
                )
            }
            val rules = parseJar(ext, file).rules
            val (enabled, amount, dynamic) = rules
            val fields = rules.associateBy { it.name }
            assertEquals(rules.size, fields.size)

            fun checkField(
                name: String,
                type: String,
                value: String?,
            ) {
                val field = fields.getValue(name)
                assertEquals(type, field.type, name)
                assertEquals(value, field.value, name)
            }
            checkField("boxed", "boolean", "false")
            checkField("small", "byte", "-8")
            checkField("medium", "short", "512")
            checkField("limit", "int", "36000")
            checkField("large", "long", "5000000000")
            checkField("ratio", "float", "1.25")
            checkField("distance", "double", "-2.75")
            checkField("letter", "char", "A")
            checkField("constant", "boolean", "true")
            checkField("computed", "int", null)
            checkField("unknown", "boolean", null)
            assertEquals(listOf("true", "false"), fields.getValue("boxed").options)
            for (
            (suffix, expected) in
            mapOf(
                "" to "false",
                "Byte" to "0",
                "Short" to "0",
                "Int" to "0",
                "Long" to "0",
                "Float" to "0.0",
                "Double" to "0.0",
                "Char" to "\u0000",
            )
            ) {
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
            assertEquals(listOf("Must be positive"), enabled.validators)
            assertEquals("Legacy", enabled.description)
            assertEquals("true", enabled.value)
            assertEquals(listOf("creative"), enabled.categories)
            assertEquals(listOf("Between 4 and 80", "Check"), amount.validators)
            assertEquals("42", amount.value)
            assertEquals("Count", amount.description)
            assertEquals(listOf("one", "two"), amount.extras)
            assertFalse(amount.strict)
            assertNull(dynamic.value)
        }
    }
}
