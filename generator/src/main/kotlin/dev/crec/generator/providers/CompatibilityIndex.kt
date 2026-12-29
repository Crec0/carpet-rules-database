package dev.crec.generator.providers

import dev.crec.generator.moshi
import dev.crec.generator.writeIfChanged
import java.io.File
import java.security.MessageDigest
import java.time.Instant

internal fun String.cacheKey(): String =
    java.util.HexFormat
        .of()
        .formatHex(MessageDigest.getInstance("SHA-256").digest(toByteArray()))

/** Git hosts omit Minecraft versions. Cache each JAR's dependency constraints by asset key. */
class CompatibilityIndex(
    private val file: File,
) {
    data class Scan(
        val key: String,
        val requirements: List<String>,
        val repo: String? = null,
    )

    private val adapter = moshi.adapter(Array<Scan>::class.java)
    private val entries =
        if (file.exists()) {
            requireNotNull(adapter.fromJson(file.readText())).associateByTo(linkedMapOf()) { it.key }
        } else {
            linkedMapOf()
        }

    fun resolve(
        repo: String,
        assets: List<ReleaseAsset>,
        limit: Int,
        games: Set<String>,
        jars: TemporaryJars,
    ): List<ReleaseAsset> {
        fun key(asset: ReleaseAsset): String {
            val host = asset.publicationUrl.substringBefore("/releases/")
            val revision = if (asset.id == asset.revision) "" else ":${asset.revision}"
            return "$host#${asset.id}$revision".cacheKey()
        }

        val keys = assets.associateWith(::key)
        for (key in keys.values) {
            val scan = entries[key] ?: continue
            if (scan.repo != repo) entries[key] = scan.copy(repo = repo)
        }

        val ordered = assets.filter { it.isStable() }.sortedByDescending { Instant.parse(it.published) }
        val unseen = ordered.asSequence().filter { keys.getValue(it) !in entries }
        println("[compatibility] Checking ${ordered.size} assets, up to $limit new JARs")
        for (asset in unseen.take(limit)) {
            println("[compatibility] Reading Minecraft requirements for ${asset.version}")
            val key = keys.getValue(asset)
            entries[key] = Scan(key, fabricRequirements(jars.get(asset)), repo)
        }
        return ordered.mapNotNull { release ->
            val scan = entries[keys.getValue(release)] ?: return@mapNotNull null
            release.copy(minecraft = compatible(scan.requirements, games))
        }
    }

    fun retainRepositories(
        repos: Set<String>,
        dropOwnerless: Boolean,
    ): Int {
        val before = entries.size
        entries.values.removeAll { scan ->
            if (scan.repo == null) dropOwnerless else scan.repo !in repos
        }
        return before - entries.size
    }

    fun save() = file.writeIfChanged(adapter.indent("  ").toJson(entries.values.toTypedArray()))
}
