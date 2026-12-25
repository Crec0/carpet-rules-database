package dev.crec.generator.providers

import dev.crec.generator.moshi
import dev.crec.generator.writeIfChanged
import java.io.File
import java.security.MessageDigest
import java.time.Instant

internal fun String.cacheKey(): String =
    java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(toByteArray()))

/** Git hosting APIs lack game tags. Retain predicates and opaque asset keys only. */
class CompatibilityIndex(private val file: File) {
    data class Scan(val key: String, val requirements: List<String>)

    private val adapter = moshi.adapter(Array<Scan>::class.java)
    private val entries =
        if (file.exists())
            requireNotNull(adapter.fromJson(file.readText())).associateByTo(linkedMapOf()) { it.key }
        else linkedMapOf()

    fun resolve(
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

        val ordered = assets.sortedByDescending { Instant.parse(it.published) }
        val last = ordered.firstOrNull { key(it) in entries }?.let { Instant.parse(it.published) }
        val unseen = ordered.filter {
            key(it) !in entries && (last == null || !Instant.parse(it.published).isBefore(last))
        }
        // Process new uploads oldest first if a batch cannot fit, preserving the cursor.
        val batch = if (last == null) unseen.take(limit) else unseen.takeLast(limit).asReversed()
        for (asset in batch) {
            val scan = Scan(key(asset), fabricRequirements(jars.get(asset)))
            entries[scan.key] = scan
        }
        return ordered.mapNotNull { release ->
            val scan = entries[key(release)] ?: return@mapNotNull null
            release.copy(minecraft = compatible(scan.requirements, games))
        }
    }

    fun save() = file.writeIfChanged(adapter.indent("  ").toJson(entries.values.toTypedArray()))
}
