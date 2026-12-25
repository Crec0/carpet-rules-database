package dev.crec.generator.providers

import dev.crec.generator.processor.json
import java.io.File
import java.time.Instant
import java.util.zip.ZipFile
import net.fabricmc.loader.api.Version
import net.fabricmc.loader.api.metadata.version.VersionPredicate

private data class Game(val version: String, val version_type: String)

val stableGames by lazy {
    fetch<Array<Game>>("https://api.modrinth.com/v2/tag/game_version")
        .filter { it.version_type == "release" }
        .map { it.version }
        .toSet()
        .also { check(it.isNotEmpty()) }
}

private val preview =
    Regex("""(?i)(?:^|[^a-z])(?:snapshot|alpha|beta|pre(?:-?release)?|rc|\d\d[wW]\d\d[a-z])(?:[^a-z]|$)""")

fun ReleaseAsset.isStable() = !preview.containsMatchIn(version) && !preview.containsMatchIn(file)

fun latest(releases: List<ReleaseAsset>, stable: Set<String>): List<ReleaseAsset> {
    val claimed = hashSetOf<String>()
    return releases
        .filter { it.isStable() }
        .sortedWith(
            compareByDescending<ReleaseAsset> { Instant.parse(it.published) }.thenBy { it.downloadUrl }
        )
        .mapNotNull { release ->
            val games = release.minecraft.filter { it in stable && claimed.add(it) }
            if (games.isEmpty()) null else release.copy(minecraft = games)
        }
}

fun fabricRequirements(file: File): List<String> =
    ZipFile(file).use { jar ->
        val entry = jar.getEntry("fabric.mod.json") ?: return emptyList()
        fabricRequirements(jar.getInputStream(entry).bufferedReader().use { it.readText() })
    }

internal fun fabricRequirements(text: String): List<String> {
    val mod = json.fromJson(text) as? Map<*, *>
    return when (val mc = (mod?.get("depends") as? Map<*, *>)?.get("minecraft")) {
        is String -> listOf(mc)
        is List<*> -> mc.filterIsInstance<String>()
        else -> emptyList()
    }
}

fun compatible(requirements: List<String>, games: Set<String>): List<String> {
    val predicates = requirements.mapNotNull { runCatching { VersionPredicate.parse(it) }.getOrNull() }
    return games.filter { game -> predicates.any { it.test(Version.parse(game)) } }
}
