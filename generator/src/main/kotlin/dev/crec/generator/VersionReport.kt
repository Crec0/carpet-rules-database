package dev.crec.generator

import dev.crec.generator.providers.ReleaseAsset
import java.io.File

class VersionReport(
    private val file: File,
) {
    private val adapter = moshi.adapter(Any::class.java).indent("  ")
    private val rows = sortedMapOf<String, Any>()

    init {
        if (file.exists()) {
            val existing = adapter.fromJson(file.readText()) as Map<*, *>
            for ((repo, games) in existing) {
                rows[repo as String] = requireNotNull(games)
            }
        }
    }

    private fun state(
        repo: String,
        game: String,
    ) = (rows[repo] as? Map<*, *>)?.get(game) as? Map<*, *>

    fun needsScan(
        repo: String,
        asset: ReleaseAsset,
        database: RuleDatabase,
    ): Boolean =
        asset.minecraft.any { game ->
            val old = state(repo, game)
            val known = database.hasGame(repo, game, asset)
            when {
                old == null -> !known
                old["id"] != asset.id || old["revision"] != asset.revision -> true
                old["status"] == "empty" -> false
                else -> !known || old["parsed"] != true
            }
        }

    fun record(
        repo: String,
        selected: List<ReleaseAsset>,
        database: RuleDatabase,
        scanned: Set<ReleaseAsset>,
        failures: Set<ReleaseAsset>,
    ) {
        val games = linkedMapOf<String, Map<String, Any>>()
        for (release in selected) {
            for (game in release.minecraft) {
                val single = release.copy(minecraft = listOf(game))
                val status =
                    when {
                        release in failures -> "failed"
                        release !in scanned && needsScan(repo, single, database) -> "pending"
                        database.has(repo, single) -> "parsed"
                        else -> "empty"
                    }
                games[game] =
                    mapOf(
                        "selected" to release.version,
                        "id" to release.id,
                        "revision" to release.revision,
                        "published" to release.published,
                        "url" to release.publicationUrl,
                        "parsed" to (status == "parsed"),
                        "status" to status,
                    )
            }
        }
        rows[repo] = games
    }

    fun unavailable(repo: String) {
        rows.putIfAbsent(repo, mapOf("error" to "No stable releases with declared Minecraft compatibility"))
    }

    fun recordSource(
        repo: String,
        source: SourceReference,
    ) {
        rows[repo] = mapOf("source" to source)
    }

    fun retainRepositories(repos: Set<String>): Int {
        val before = rows.size
        rows.keys.retainAll(repos)
        return before - rows.size
    }

    fun save() = file.writeIfChanged(adapter.toJson(rows))
}
