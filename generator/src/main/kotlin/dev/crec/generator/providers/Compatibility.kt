package dev.crec.generator.providers

import dev.crec.generator.processor.json
import net.fabricmc.loader.api.Version
import net.fabricmc.loader.api.metadata.version.VersionPredicate
import java.io.File
import java.time.Instant
import java.util.zip.ZipFile

private data class Game(
    val version: String,
    val version_type: String,
)

val stableGames by lazy {
    val games = fetch<Array<Game>>("https://api.modrinth.com/v2/tag/game_version")
    val releases = games.filter { it.version_type == "release" }
    val versions = releases.mapTo(linkedSetOf()) { it.version }
    check(versions.isNotEmpty())
    versions
}

private val preview =
    Regex("""(?i)(?:^|[^a-z])(?:snapshot|alpha|beta|pre(?:-?release)?|rc|\d\d[wW]\d\d[a-z])(?:[^a-z]|$)""")

fun ReleaseAsset.isStable() = !preview.containsMatchIn(version) && !preview.containsMatchIn(file)

fun latest(
    releases: List<ReleaseAsset>,
    stable: Set<String>,
): List<ReleaseAsset> {
    val newestFirst =
        compareByDescending<ReleaseAsset> { Instant.parse(it.published) }
            .thenBy { it.downloadUrl }
    val candidates = releases.filter { it.isStable() }.sortedWith(newestFirst)
    val claimed = hashSetOf<String>()
    val selected = mutableListOf<ReleaseAsset>()
    for (release in candidates) {
        val games = release.minecraft.filter { it in stable && claimed.add(it) }
        if (games.isNotEmpty()) {
            selected.add(release.copy(minecraft = games))
        }
    }
    return selected
}

fun fabricRequirements(file: File): List<String> =
    ZipFile(file).use { jar ->
        val entry = jar.getEntry("fabric.mod.json") ?: return emptyList()
        fabricRequirements(jar.getInputStream(entry).bufferedReader().use { it.readText() })
    }

internal fun fabricRequirements(text: String): List<String> {
    val mod = json.fromJson(text) as? Map<*, *>
    val dependencies = mod?.get("depends") as? Map<*, *>
    return when (val mc = dependencies?.get("minecraft")) {
        is String -> listOf(mc)
        is List<*> -> mc.filterIsInstance<String>()
        else -> emptyList()
    }
}

fun compatible(
    requirements: List<String>,
    games: Set<String>,
): List<String> {
    val predicates = requirements.mapNotNull { runCatching { VersionPredicate.parse(it) }.getOrNull() }
    return games.filter { game -> predicates.any { it.test(Version.parse(game)) } }
}
