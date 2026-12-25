package dev.crec.generator.providers

import dev.crec.generator.config.CarpetExtension
import dev.crec.generator.config.PublicationSource
import dev.crec.generator.moshi

data class ReleaseAsset(
    val file: String,
    val downloadUrl: String,
    val version: String,
    val minecraft: List<String> = emptyList(),
    val published: String = "",
    val id: String = "",
    val publicationUrl: String = "",
    val revision: String = id,
)

private data class GitlabLink(val id: Long, val name: String, val direct_asset_url: String)

private data class GitlabAssets(val links: List<GitlabLink>)

private data class Gitlab(val tag_name: String, val released_at: String, val assets: GitlabAssets)

private data class Asset(val name: String, val browser_download_url: String, val id: Long)

private data class CodebergRepository(val has_releases: Boolean)

private data class GitRelease(
    val tag_name: String,
    val assets: List<Asset>?,
    val html_url: String,
    val draft: Boolean,
    val prerelease: Boolean,
    val published_at: String?,
)

private data class ModFile(
    val filename: String,
    val url: String,
    val primary: Boolean,
    val hashes: Map<String, String>,
)

private data class Version(
    val id: String,
    val date_published: String,
    val version_type: String,
    val version_number: String,
    val game_versions: List<String>,
    val files: List<ModFile>,
)

private data class CurseFile(
    val id: Long,
    val releaseType: Int,
    val dateCreated: String,
    val fileName: String,
    val gameVersions: List<String>,
)

private data class Page(val data: List<CurseFile>, val pagination: Pagination)

private data class Pagination(val index: Int, val totalCount: Int)

internal inline fun <reified T> fetch(url: String): T =
    request(url, metadata = true).use {
        requireNotNull(moshi.adapter(T::class.java).fromJson(it.body.source()))
    }

private fun String.jar() =
    endsWith(".jar", true) &&
        !substringBeforeLast('.').substringAfterLast('-').lowercase().let {
            it in setOf("sources", "dev", "javadoc")
        }

fun CarpetExtension.releases(): Sequence<ReleaseAsset> = sequence {
    val id = projectId
    when (source) {
        PublicationSource.MODRINTH -> {
            for (v in fetch<Array<Version>>("https://api.modrinth.com/v2/project/$id/version")) {
                if (v.version_type != "release") continue
                val jars = v.files.filter { it.filename.jar() }
                for (f in jars.filter { it.primary }.ifEmpty { jars }) yield(
                    ReleaseAsset(
                        f.filename,
                        f.url,
                        v.version_number,
                        v.game_versions,
                        v.date_published,
                        v.id,
                        "https://modrinth.com/mod/$id/version/${v.id}",
                        f.hashes["sha512"] ?: v.id,
                    )
                )
            }
        }

        PublicationSource.GITLAB -> {
            var page = 1
            val api = GitRepository(this@releases, id).api
            do {
                val batch = fetch<Array<Gitlab>>("$api/releases?per_page=100&page=${page++}")
                for (v in batch) for (f in v.assets.links.filter { it.name.jar() }) yield(
                    ReleaseAsset(
                        f.name,
                        f.direct_asset_url,
                        v.tag_name,
                        published = v.released_at,
                        id = f.id.toString(),
                        revision = f.direct_asset_url.cacheKey(),
                        publicationUrl =
                            "https://gitlab.com/$id/-/releases/" +
                                java.net.URLEncoder.encode(
                                        v.tag_name,
                                        Charsets.UTF_8,
                                    )
                                    .replace("+", "%20"),
                    )
                )
            } while (batch.size == 100)
        }

        PublicationSource.GITHUB,
        PublicationSource.CODEBERG -> {
            val api = GitRepository(this@releases, id).api
            val codeberg = source == PublicationSource.CODEBERG
            val size = if (codeberg) 50 else 100
            val query = if (codeberg) "limit=$size" else "per_page=$size"
            var page = 1
            do {
                val batch =
                    try {
                        fetch<Array<GitRelease>>("$api/releases?$query&page=$page")
                    } catch (e: HttpStatusException) {
                        // Forgejo returns 404 when the repository owner disables releases.
                        if (
                            codeberg &&
                                page == 1 &&
                                e.status == 404 &&
                                !fetch<CodebergRepository>(api).has_releases
                        )
                            return@sequence
                        throw e
                    }
                page++
                for (v in batch.filterNot { it.draft || it.prerelease }) for (f in
                    v.assets.orEmpty().filter { it.name.jar() }) yield(
                    ReleaseAsset(
                        f.name,
                        f.browser_download_url,
                        v.tag_name,
                        published = v.published_at ?: continue,
                        id = f.id.toString(),
                        publicationUrl = v.html_url,
                    )
                )
            } while (batch.size == size)
        }

        PublicationSource.CURSEFORGE -> {
            var pageIndex = 0
            var seen = 0
            do {
                val page =
                    fetch<Page>(
                        "https://www.curseforge.com/api/v1/mods/$id/files?pageSize=50&pageIndex=$pageIndex"
                    )
                check(page.pagination.index == pageIndex) { "Unexpected CurseForge page for $id" }
                for (f in page.data.filter { it.releaseType == 1 && it.fileName.jar() }) {
                    val path = "${f.id / 1000}/${f.id % 1000}"
                    val url =
                        okhttp3.HttpUrl.Builder()
                            .scheme("https")
                            .host("edge.forgecdn.net")
                            .addPathSegments("files/$path")
                            .addPathSegment(f.fileName)
                            .build()
                    yield(
                        ReleaseAsset(
                            f.fileName,
                            url.toString(),
                            f.fileName.removeSuffix(".jar"),
                            f.gameVersions,
                            f.dateCreated,
                            f.id.toString(),
                            "https://www.curseforge.com/projects/$id/files/${f.id}",
                        )
                    )
                }
                pageIndex++
                seen += page.data.size
            } while (page.data.isNotEmpty() && seen < page.pagination.totalCount)
        }
    }
}
