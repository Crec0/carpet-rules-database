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

private data class GitlabLink(
    val id: Long,
    val name: String,
    val direct_asset_url: String,
)

private data class GitlabAssets(
    val links: List<GitlabLink>,
)

private data class Gitlab(
    val tag_name: String,
    val released_at: String,
    val assets: GitlabAssets,
)

private data class Asset(
    val name: String,
    val browser_download_url: String,
    val id: Long,
)

private data class CodebergRepository(
    val has_releases: Boolean,
)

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

private data class Page(
    val data: List<CurseFile>,
    val pagination: Pagination,
)

private data class Pagination(
    val index: Int,
    val totalCount: Int,
)

internal inline fun <reified T> fetch(url: String): T =
    request(url, metadata = true).use {
        requireNotNull(moshi.adapter(T::class.java).fromJson(it.body.source()))
    }

private fun String.isModJar(): Boolean {
    if (!endsWith(".jar", true)) return false
    val classifier = substringBeforeLast('.').substringAfterLast('-').lowercase()
    return classifier !in setOf("sources", "dev", "javadoc")
}

fun CarpetExtension.releases(): Sequence<ReleaseAsset> =
    when (source) {
        PublicationSource.MODRINTH -> modrinthReleases(projectId)
        PublicationSource.GITLAB -> gitlabReleases()
        PublicationSource.GITHUB, PublicationSource.CODEBERG -> gitReleases()
        PublicationSource.CURSEFORGE -> curseForgeReleases(projectId)
    }

private fun modrinthReleases(id: String): Sequence<ReleaseAsset> =
    sequence {
        val versions = fetch<Array<Version>>("https://api.modrinth.com/v2/project/$id/version")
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

private fun CarpetExtension.gitlabReleases(): Sequence<ReleaseAsset> =
    sequence {
        val api = GitRepository(this@gitlabReleases, projectId).api
        var page = 1
        do {
            val batch = fetch<Array<Gitlab>>("$api/releases?per_page=100&page=$page")
            page++
            for (release in batch) {
                val tag =
                    java.net.URLEncoder
                        .encode(release.tag_name, Charsets.UTF_8)
                        .replace("+", "%20")
                for (link in release.assets.links) {
                    if (!link.name.isModJar()) continue
                    val asset =
                        ReleaseAsset(
                            file = link.name,
                            downloadUrl = link.direct_asset_url,
                            version = release.tag_name,
                            published = release.released_at,
                            id = link.id.toString(),
                            revision = link.direct_asset_url.cacheKey(),
                            publicationUrl = "https://gitlab.com/$projectId/-/releases/$tag",
                        )
                    yield(asset)
                }
            }
        } while (batch.size == 100)
    }

private fun CarpetExtension.gitReleases(): Sequence<ReleaseAsset> =
    sequence {
        val api = GitRepository(this@gitReleases, projectId).api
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
                    val missingFirstPage = codeberg && page == 1 && e.status == 404
                    if (missingFirstPage && !fetch<CodebergRepository>(api).has_releases) {
                        return@sequence
                    }
                    throw e
                }
            page++
            for (release in batch) {
                if (release.draft || release.prerelease) continue
                val published = release.published_at ?: continue
                for (file in release.assets.orEmpty()) {
                    if (!file.name.isModJar()) continue
                    val asset =
                        ReleaseAsset(
                            file = file.name,
                            downloadUrl = file.browser_download_url,
                            version = release.tag_name,
                            published = published,
                            id = file.id.toString(),
                            publicationUrl = release.html_url,
                        )
                    yield(asset)
                }
            }
        } while (batch.size == size)
    }

private fun curseForgeReleases(id: String): Sequence<ReleaseAsset> =
    sequence {
        var pageIndex = 0
        var seen = 0
        do {
            val page =
                fetch<Page>(
                    "https://www.curseforge.com/api/v1/mods/$id/files?pageSize=50&pageIndex=$pageIndex",
                )
            check(page.pagination.index == pageIndex) { "Unexpected CurseForge page for $id" }
            for (file in page.data) {
                if (file.releaseType != 1 || !file.fileName.isModJar()) continue
                val path = "${file.id / 1000}/${file.id % 1000}"
                val url =
                    okhttp3.HttpUrl
                        .Builder()
                        .scheme("https")
                        .host("edge.forgecdn.net")
                        .addPathSegments("files/$path")
                        .addPathSegment(file.fileName)
                        .build()
                val asset =
                    ReleaseAsset(
                        file = file.fileName,
                        downloadUrl = url.toString(),
                        version = file.fileName.removeSuffix(".jar"),
                        minecraft = file.gameVersions,
                        published = file.dateCreated,
                        id = file.id.toString(),
                        publicationUrl = "https://www.curseforge.com/projects/$id/files/" + file.id,
                    )
                yield(asset)
            }
            pageIndex++
            seen += page.data.size
        } while (page.data.isNotEmpty() && seen < page.pagination.totalCount)
    }
