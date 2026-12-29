package dev.crec.generator.providers

import java.io.File
import java.util.zip.ZipFile

class TemporaryJars(
    private val fetch: (ReleaseAsset, File) -> Unit = { asset, file ->
        request(asset.downloadUrl).use { response ->
            file.outputStream().use { response.body.byteStream().copyTo(it) }
        }
    },
) : AutoCloseable {
    private val jars = mutableMapOf<String, File>()

    fun get(asset: ReleaseAsset): File =
        jars.getOrPut(asset.downloadUrl) {
            val file = File.createTempFile("carpet-release-", ".jar")
            try {
                println("[jar] Downloading ${asset.version}")
                fetch(asset, file)
                ZipFile(file).close()
                file
            } catch (e: Throwable) {
                file.delete()
                throw e
            }
        }

    override fun close() {
        for (file in jars.values) {
            if (!file.delete()) file.deleteOnExit()
        }
        jars.clear()
    }
}
