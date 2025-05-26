package dev.crec.generator

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import dev.crec.generator.cache.CacheManager
import dev.crec.generator.providers.curseforge.CurseforgeProvider
import dev.crec.generator.repo.Repository
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.Executors


internal class LoggingInterceptor : Interceptor {
    @Throws(IOException::class)
    override fun intercept(chain: Interceptor.Chain): Response {
        val request: Request = chain.request()
        val t1 = System.nanoTime()
        println(
            String.format(
                "Sending request %s on %s%n%s",
                request.url, chain.connection(), request.headers
            )
        )
        val response: Response = chain.proceed(request)
        val t2 = System.nanoTime()
        println(
            String.format(
                "Received response for %s in %.1fms%n%s",
                response.request.url, (t2 - t1) / 1e6, response.headers
            )
        )
        return response
    }
}

val dispatcher = Executors.newVirtualThreadPerTaskExecutor().asCoroutineDispatcher()

val client = OkHttpClient.Builder().build()

val moshi: Moshi = Moshi.Builder()
    .addLast(KotlinJsonAdapterFactory())
    .build()

val cacheManager = CacheManager(moshi)

fun main(args: Array<String>) {
    cacheManager.load()
    val cf = CurseforgeProvider(client, moshi)
    val repo = Repository.load()
    runBlocking {
//        cf.processLocal("349239")
//        cf.processLocal("carpet-tis-addition-v1.66.1-mc1.21.5.jar")
//        cf.processLocal("carpet-tis-addition-mc1.15.2-v1.29.0.jar")
    }
    cacheManager.save()
}
