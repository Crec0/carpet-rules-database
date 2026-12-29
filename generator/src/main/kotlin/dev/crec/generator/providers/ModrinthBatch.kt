package dev.crec.generator.providers

import dev.crec.generator.moshi
import dev.crec.generator.writeIfChanged
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.File
import java.time.LocalDate

private const val API = "https://api.modrinth.com/v2"
private const val BATCH_SIZE = 100

private data class Project(
    val id: String,
    val slug: String,
    val updated: String,
    val versions: List<String>,
)

private data class Snapshot(
    val fingerprint: String,
    val day: Long,
    val releases: List<ReleaseAsset>,
)

private data class ModFile(
    val filename: String,
    val url: String,
    val primary: Boolean,
    val hashes: Map<String, String>,
)

private data class Version(
    val project_id: String,
    val id: String,
    val date_published: String,
    val version_type: String,
    val version_number: String,
    val game_versions: List<String>,
    val files: List<ModFile>,
)

private fun assets(
    id: String,
    versions: List<Version>,
): Sequence<ReleaseAsset> =
    sequence {
        for (version in versions) {
            if (version.version_type != "release") continue

            val jars = version.files.filter { it.filename.isModJar() }
            val primary = jars.filter { it.primary }
            for (file in primary.ifEmpty { jars }) {
                val asset =
                    ReleaseAsset(
                        file = file.filename,
                        downloadUrl = file.url,
                        version = version.version_number,
                        minecraft = version.game_versions,
                        published = version.date_published,
                        id = version.id,
                        publicationUrl = "https://modrinth.com/mod/$id/version/" + version.id,
                        revision = file.hashes["sha512"] ?: version.id,
                    )
                yield(asset)
            }
        }
    }

private fun batchUrl(
    endpoint: String,
    ids: List<String>,
): String {
    val json = moshi.adapter(Array<String>::class.java).toJson(ids.toTypedArray())
    return endpoint
        .toHttpUrl()
        .newBuilder()
        .addQueryParameter("ids", json)
        .build()
        .toString()
}

private fun <T> bulk(block: () -> T): T? =
    try {
        block()
    } catch (e: Exception) {
        if (e is InterruptedException) throw e
        println("[modrinth] Bulk lookup failed (${e.javaClass.simpleName}), using individual requests")
        null
    }

internal class ModrinthBatch(
    private val directory: File = File("build/metadata/modrinth"),
    private val api: String = API,
    private val day: Long = LocalDate.now().toEpochDay(),
) {
    private val adapter = moshi.adapter(Snapshot::class.java)
    private val fingerprints = mutableMapOf<String, String>()
    private val ready = mutableMapOf<String, List<ReleaseAsset>>()

    private fun file(id: String) = File(directory, id.cacheKey() + ".json")

    private fun cached(
        id: String,
        fingerprint: String,
    ): List<ReleaseAsset>? {
        val path = file(id)
        if (!path.exists()) return null
        val snapshot = runCatching { adapter.fromJson(path.readText()) }.getOrNull() ?: return null
        if (snapshot.fingerprint != fingerprint || day - snapshot.day !in 0L..6L) return null
        return snapshot.releases
    }

    fun prepare(ids: List<String>) {
        if (ids.size < 2) return
        val pending = linkedMapOf<String, Project>()
        for (batch in ids.chunked(BATCH_SIZE)) {
            val projects = bulk { fetch<Array<Project>>(batchUrl("$api/projects", batch)) } ?: continue
            for (id in batch) {
                val project = projects.find { it.id == id } ?: projects.find { it.slug == id } ?: continue
                val fingerprint = "${project.id}:${project.updated}:${project.versions.sorted()}".cacheKey()
                val releases = cached(id, fingerprint)
                if (releases != null) {
                    ready[id] = releases
                } else {
                    fingerprints[id] = fingerprint
                    if (project.versions.size <= BATCH_SIZE) pending[id] = project
                }
            }
        }
        println("[modrinth] Reusing ${ready.size} of ${ids.size} release lists")
        loadVersions(pending)
    }

    private fun loadVersions(pending: Map<String, Project>) {
        val versionIds = pending.values.flatMap { it.versions }.distinct()
        val versions = mutableMapOf<String, Version>()
        for (batch in versionIds.chunked(BATCH_SIZE)) {
            val result = bulk { fetch<Array<Version>>(batchUrl("$api/versions", batch)) } ?: break
            result.associateByTo(versions) { it.id }
        }
        for ((id, project) in pending) {
            val rows = project.versions.mapNotNull { versions[it] }
            if (rows.size != project.versions.size || rows.any { it.project_id != project.id }) continue
            ready[id] = assets(id, rows).toList()
        }
    }

    fun releases(id: String): List<ReleaseAsset> {
        val releases =
            ready[id] ?: assets(id, fetch<Array<Version>>("$api/project/$id/version").toList()).toList()
        val fingerprint = fingerprints.remove(id) ?: return releases
        val snapshot = Snapshot(fingerprint, day, releases)
        try {
            file(id).writeIfChanged(adapter.toJson(snapshot))
        } catch (e: java.io.IOException) {
            println("[modrinth] Could not cache $id: ${e.message}")
        }
        return releases
    }
}
