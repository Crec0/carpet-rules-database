package dev.crec.generator.providers.curseforge

import com.squareup.moshi.Moshi
import com.squareup.moshi.adapter
import dev.crec.generator.cacheManager
import dev.crec.generator.execute
import dev.crec.generator.getRequest
import dev.crec.generator.mapConcurrently
import dev.crec.generator.providers.ModProvider
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.buffer
import java.lang.classfile.Attributes
import java.lang.classfile.ClassFile
import java.util.zip.ZipInputStream


class CurseforgeProvider(
    override val client: OkHttpClient, override val moshi: Moshi
) : ModProvider {

    @OptIn(ExperimentalStdlibApi::class)
    private val curseAdapter = moshi.adapter<FilesResponseSchema>()

    private fun filterCachedVersions(projectId: String, metadataList: List<ModFileMetadata>): List<ModFileMetadata> {
        return metadataList.filterNot { cacheManager.isCached(projectId, it.id) }.take(1)
    }

    override suspend fun process(projectId: String) {
        val modRequest = projectId.toCurseURL().getRequest()
        val metadata = client.execute(modRequest).use { curseAdapter.fromJson(it.body.string()) }
            ?: throw IllegalStateException("Metadata should be valid")

        val uncachedVersions = filterCachedVersions(projectId, metadata.data)

        uncachedVersions.mapConcurrently(5) { meta ->
            val cdnReq = meta.toCDN().getRequest()
            val bytes = client.execute(cdnReq).use { it.body.bytes() }

            ZipInputStream(bytes.inputStream()).use { it ->
                var entry = it.nextEntry
                while (entry != null) {
                    println(entry.name)
                    entry = it.nextEntry
                }
            }

            cacheManager.addToCache(projectId, meta.id)
        }
    }

    companion object {
        private fun String.toCurseURL() = HttpUrl
            .Builder()
            .scheme("https")
            .host("curseforge.com")
            .addPathSegments("api/v1/mods")
            .addPathSegment(this)
            .addPathSegment("files")
            .addQueryParameter("pageSize", "10000")
            .build()
    }
}
    