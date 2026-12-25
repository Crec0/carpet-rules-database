package dev.crec.generator.processor

import dev.crec.generator.config.CarpetExtension
import dev.crec.generator.moshi
import dev.crec.generator.providers.ReleaseAsset
import dev.crec.generator.providers.cacheKey
import java.io.File
import java.lang.classfile.ClassFile
import java.util.zip.ZipFile

/** Share base mod validators and enum constants only when they agree across target games. */
class ValidatorLibraries {
    private val byGame = mutableMapOf<String, Map<String, Entry>>()
    private val adapter = moshi.adapter(Array<Entry>::class.java)

    private data class Entry(
        val path: String,
        val text: String? = null,
        val constants: List<String> = emptyList(),
    )

    fun register(project: CarpetExtension, release: ReleaseAsset, file: File? = null) {
        val key = (release.publicationUrl + "#" + release.revision).cacheKey()
        val cache = File("build/metadata/validators", "$key.json")
        val entries =
            when {
                file != null ->
                    extract(project, file).also {
                        cache.parentFile.mkdirs()
                        cache.writeText(adapter.toJson(it))
                    }

                cache.exists() -> requireNotNull(adapter.fromJson(cache.readText()))
                else -> return
            }
        val index = entries.associateBy { it.path }
        for (game in release.minecraft) byGame[game] = index
    }

    fun common(games: List<String>) = shared(games) { it.text }

    fun commonEnums(games: List<String>) = shared(games) { it.constants.ifEmpty { null } }

    private fun <T : Any> shared(games: List<String>, select: (Entry) -> T?): Map<String, T> {
        val first = byGame[games.firstOrNull()] ?: return emptyMap()
        return buildMap {
            for ((path, entry) in first) {
                val value = select(entry) ?: continue
                if (games.all { byGame[it]?.get(path)?.let(select) == value }) put(path, value)
            }
        }
    }

    private fun extract(project: CarpetExtension, file: File): Array<Entry> =
        ZipFile(file).use { zip ->
            val resolver = Validators(zip, zip.translations(project))
            zip.entries()
                .asSequence()
                .filter { it.name.endsWith(".class") }
                .mapNotNull { entry ->
                    val model = ClassFile.of().parse(zip.getInputStream(entry).use { it.readBytes() })
                    val path = entry.name.removeSuffix(".class")
                    val constants = model.enumOptions()
                    val text =
                        if (
                            model.methods().any {
                                it.methodName().equalsString("description") ||
                                    it.methodName().equalsString("errorMessage")
                            }
                        )
                            resolver.lookup(path)
                        else null
                    if (text == null && constants.isEmpty()) null else Entry(path, text, constants)
                }
                .toList()
                .toTypedArray()
        }
}
