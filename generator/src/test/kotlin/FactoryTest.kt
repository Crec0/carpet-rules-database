import dev.crec.generator.config.CarpetExtension
import dev.crec.generator.config.PublicationSource
import dev.crec.generator.processor.parseJar
import dev.crec.generator.processor.parseRelease
import dev.crec.generator.providers.ReleaseAsset
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.*

class FactoryTest {
    private fun archive(vararg contents: Pair<String, ByteArray>): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            for ((name, data) in contents) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
            }
        }
        return output.toByteArray()
    }

    @Test
    fun configuredFactoryAndNestedCompatibility() {
        val settings = javaClass.getResourceAsStream("/FactorySettings.class")!!.use { it.readBytes() }
        val inner =
            archive(
                "FactorySettings.class" to settings,
                "FactorySettings\$Mode.class" to
                    javaClass.getResourceAsStream("/FactorySettings\$Mode.class")!!.use { it.readBytes() },
                "fabric.mod.json" to """{"depends":{"minecraft":"1.20.x"}}""".toByteArray(),
                "assets/demo/lang/en_us.json" to
                    """{"demo.rule.speed.desc":"Speed","demo.rule.speed.extra.10":"ten","demo.rule.speed.extra.2":"two","demo.rule.mode.additional.1":"Check"}"""
                        .toByteArray(),
            )
        withTempFile { file ->
            file.writeBytes(inner)
            val ext = CarpetExtension("demo", PublicationSource.MODRINTH, parser = "rulefactory")
            assertTrue(parseJar(ext.copy(parser = "annotations"), file).rules.isEmpty())
            val rules = parseJar(ext, file).rules
            val mode = rules.single { it.name == "mode" }
            assertEquals("Mode", mode.type)
            assertEquals("second", mode.value)
            assertTrue(mode.strict)
            assertEquals(listOf("first", "second"), mode.options)
            assertEquals(listOf("Check"), mode.validators)
            val enabled = rules.single { it.name == "enabled" }
            assertEquals("boolean", enabled.type)
            assertEquals("false", enabled.value)
            assertEquals("false", rules.single { it.name == "boxed" }.value)
            assertEquals("boolean", rules.single { it.name == "boxed" }.type)
            assertEquals("char", rules.single { it.name == "letter" }.type)
            assertEquals("A", rules.single { it.name == "letter" }.value)
            val row = rules.single { it.name == "speed" }
            assertEquals("Speed", row.description)
            assertEquals(listOf("two", "ten"), row.extras)
            assertEquals("42", row.value)
            assertEquals(listOf("test"), row.categories)
            assertEquals(listOf("Must be positive"), row.validators)
            assertFalse(row.strict)
            file.writeBytes(
                archive(
                    "fabric.mod.json" to """{"jars":[{"file":"inner.jar"}]}""".toByteArray(),
                    "inner.jar" to inner,
                )
            )
            val release = ReleaseAsset("all.jar", "test", "1", listOf("1.20.1", "1.21"))
            val result = parseRelease(ext, release, file)
            assertEquals(listOf("1.20.1"), result.keys.single().minecraft)
            assertEquals(rules, result.values.single())
        }
    }
}
