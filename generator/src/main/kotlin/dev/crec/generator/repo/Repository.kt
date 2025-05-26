package dev.crec.generator.repo

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import mu.KLogger
import mu.KotlinLogging
import net.peanuuutz.tomlkt.Toml
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.buffer
import java.nio.charset.Charset


private val SOURCE_FILE = "repos.toml".toPath()
private val logger: KLogger = KotlinLogging.logger { }

@Serializable
data class Repository(
    val legacy: List<Extension> = listOf(),

    @SerialName("translations-json")
    val translationJson: List<Extension> = listOf(),

    @SerialName("translations-yaml")
    val translationYaml: List<Extension> = listOf()
) {
    companion object {
        fun load(): Repository {
            if (!SOURCE_FILE
                    .toFile()
                    .exists()
            ) {
                logger.info { "No $SOURCE_FILE file exists. Creating a blank one." }

                SOURCE_FILE
                    .toFile()
                    .createNewFile()

                return Repository()
            }
            FileSystem.SYSTEM
                .source(SOURCE_FILE)
                .use { fs ->
                    val contents = fs
                        .buffer()
                        .readString(Charset.defaultCharset())

                    if (contents.isEmpty()) return Repository()
                    val parsed = try {
                        Toml.decodeFromString<Repository>(contents)
                    } catch (e: IllegalArgumentException) {
                        logger.error { "Failed to parse $SOURCE_FILE" }
                        throw e
                    }
                    logger.info { "Successfully parsed $SOURCE_FILE" }

                    return parsed
                }
        }
    }
}