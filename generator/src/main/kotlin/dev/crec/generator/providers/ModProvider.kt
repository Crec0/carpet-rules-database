package dev.crec.generator.providers

import com.squareup.moshi.Moshi
import okhttp3.OkHttpClient

interface ModProvider {
    val client: OkHttpClient
    val moshi: Moshi

    suspend fun process(projectId: String)
}
