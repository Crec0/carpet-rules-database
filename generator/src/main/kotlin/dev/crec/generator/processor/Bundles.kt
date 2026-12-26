package dev.crec.generator.processor

import dev.crec.generator.config.CarpetExtension
import dev.crec.generator.providers.ReleaseAsset
import dev.crec.generator.providers.compatible
import dev.crec.generator.providers.fabricRequirements
import java.io.File
import java.util.zip.ZipFile

/** Some multi-version artifacts ship one settings implementation per nested Fabric mod. */
fun parseRelease(
    project: CarpetExtension,
    release: ReleaseAsset,
    file: File,
    libraries: ValidatorLibraries = ValidatorLibraries(),
): Map<ReleaseAsset, List<Rule>> {
    fun read(
        jar: File,
        games: List<String>,
    ) = if (project.isBaseMod) {
        parseJar(project, jar).rules
    } else {
        parseJar(project, jar, libraries.common(games), libraries.commonEnums(games)).rules
    }
    val direct = read(file, release.minecraft)
    if (direct.isNotEmpty()) {
        return mapOf(release to direct)
    }
    val remaining = release.minecraft.toMutableSet()
    val result = linkedMapOf<ReleaseAsset, List<Rule>>()
    ZipFile(file).use { zip ->
        val metadata = zip.getEntry("fabric.mod.json") ?: return emptyMap()
        val mod =
            json.fromJson(zip.getInputStream(metadata).bufferedReader().use { it.readText() }) as? Map<*, *>
        val jars = mod?.get("jars") as? List<*> ?: return emptyMap()
        for (jar in jars) {
            val name = (jar as? Map<*, *>)?.get("file") as? String ?: continue
            val entry = zip.getEntry(name) ?: continue
            if (entry.size !in 1..64L * 1024 * 1024) continue
            val temp = File.createTempFile("nested", ".jar")
            try {
                zip.getInputStream(entry).use { input ->
                    temp.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
                val versions = compatible(fabricRequirements(temp), remaining)
                if (versions.isEmpty()) continue
                val rules = read(temp, versions)
                if (rules.isEmpty()) continue
                result[release.copy(minecraft = versions)] = rules
                remaining.removeAll(versions.toSet())
                if (remaining.isEmpty()) break
            } finally {
                temp.delete()
            }
        }
    }
    return result
}
