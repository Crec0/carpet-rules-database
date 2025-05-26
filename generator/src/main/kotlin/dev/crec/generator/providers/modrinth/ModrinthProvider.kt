package dev.crec.generator.providers.modrinth

import com.squareup.moshi.Moshi
import dev.crec.generator.providers.ModProvider
import okhttp3.OkHttpClient

class ModrinthProvider(override val client: OkHttpClient, override val moshi: Moshi) : ModProvider {
    override suspend fun process(projectId: String) {
        TODO("Not yet implemented")
    }

    override suspend fun processVersion(projectId: String, fileId: String, bytes: ByteArray) {
        TODO("Not yet implemented")
    }
}
