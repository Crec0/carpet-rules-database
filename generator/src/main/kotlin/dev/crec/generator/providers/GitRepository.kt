package dev.crec.generator.providers

import dev.crec.generator.config.CarpetExtension
import dev.crec.generator.config.PublicationSource.CODEBERG
import dev.crec.generator.config.PublicationSource.GITHUB
import dev.crec.generator.config.PublicationSource.GITLAB
import java.io.File
import java.net.URLEncoder

private data class Commit(
    val sha: String? = null,
    val id: String? = null,
)

internal class GitRepository(
    project: CarpetExtension,
    private val repo: String = project.repo,
) {
    private val host = requireNotNull(project.repositoryHost)
    val api =
        when (host) {
            GITHUB -> "https://api.github.com/repos/$repo"
            GITLAB -> "https://gitlab.com/api/v4/projects/" + URLEncoder.encode(repo, Charsets.UTF_8)
            CODEBERG -> "https://codeberg.org/api/v1/repos/$repo"
            else -> error("Expected a Git host")
        }
    val commits =
        when (host) {
            GITLAB -> "$api/repository/commits?per_page=1"
            CODEBERG -> "$api/commits?limit=1&stat=false&files=false&verification=false"
            else -> "$api/commits?per_page=1"
        }

    fun head(): String {
        val commit = fetch<Array<Commit>>(commits).single()
        val revision = if (host == GITLAB) commit.id else commit.sha
        require(revision != null && revision.matches(Regex("[0-9a-f]{40}"))) { "Invalid $host commit ID" }
        return revision
    }

    fun tree(revision: String) =
        when (host) {
            GITLAB -> "https://gitlab.com/$repo/-/tree/$revision"
            CODEBERG -> "https://codeberg.org/$repo/src/commit/$revision"
            else -> "https://github.com/$repo/tree/$revision"
        }

    fun archive(revision: String) =
        when (host) {
            GITLAB -> "$api/repository/archive.zip?sha=$revision"
            CODEBERG -> "$api/archive/$revision.zip"
            else -> "https://codeload.github.com/$repo/zip/$revision"
        }
}

internal fun <T> withSourceArchive(
    url: String,
    parse: (File) -> T,
): T {
    val file = File.createTempFile("carpet-source-", ".zip")
    try {
        request(url).use { response ->
            val input = response.body.byteStream()
            file.outputStream().use { output ->
                val buffer = ByteArray(8192)
                var remaining = 64 * 1024 * 1024
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    remaining -= count
                    require(remaining >= 0) { "Source archive exceeds 64 MiB" }
                    output.write(buffer, 0, count)
                }
            }
        }
        return parse(file)
    } finally {
        if (!file.delete()) {
            file.deleteOnExit()
        }
    }
}
