package dev.crec.generator.processor

import dev.crec.generator.config.CarpetExtension
import dev.crec.generator.moshi
import dev.crec.generator.providers.ReleaseAsset
import dev.crec.generator.providers.TemporaryJars
import dev.crec.generator.providers.cacheKey
import dev.crec.generator.writeIfChanged
import java.io.File
import java.lang.classfile.ClassFile
import java.util.zip.ZipFile

/** Share base mod validators and enum constants only when they agree across target games. */
class ValidatorLibraries(
    private val directory: File = File("build/metadata/validators"),
    private val openJars: () -> TemporaryJars = { TemporaryJars() },
) {
    private val byGame = mutableMapOf<String, Lazy<Map<String, Entry>>>()
    private val adapter = moshi.adapter(Array<Entry>::class.java)

    private data class Entry(
        val path: String,
        val text: String? = null,
        val constants: List<String> = emptyList(),
    )

    fun register(
        project: CarpetExtension,
        release: ReleaseAsset,
        file: File? = null,
    ) {
        val key = (release.publicationUrl + "#" + release.revision).cacheKey()
        val cache = File(directory, "$key.json")

        fun rebuild(jar: File): Array<Entry> {
            println("[validators] Rebuilding cache for ${project.repo} / ${release.version}")
            val entries = extract(project, jar)
            cache.writeIfChanged(adapter.toJson(entries))
            return entries
        }

        fun load(): Array<Entry> {
            if (file != null) return rebuild(file)

            val cached = runCatching { adapter.fromJson(cache.readText()) }.getOrNull()
            if (cached != null) {
                println("[validators] Cache hit for ${project.repo} / ${release.version}")
                return cached
            }
            return openJars().use { rebuild(it.get(release)) }
        }

        val index = lazy { load().associateBy { it.path } }
        if (file != null) {
            index.value
        }
        for (game in release.minecraft) {
            byGame[game] = index
        }
    }

    fun common(games: List<String>) = shared(games) { it.text }

    fun commonEnums(games: List<String>) = shared(games) { it.constants.ifEmpty { null } }

    private fun <T : Any> shared(
        games: List<String>,
        select: (Entry) -> T?,
    ): Map<String, T> {
        val first = byGame[games.firstOrNull()]?.value ?: return emptyMap()
        return buildMap {
            for ((path, entry) in first) {
                val value = select(entry) ?: continue
                val shared =
                    games.all { game ->
                        val candidate = byGame[game]?.value?.get(path)
                        candidate?.let(select) == value
                    }
                if (shared) {
                    put(path, value)
                }
            }
        }
    }

    private fun extract(
        project: CarpetExtension,
        file: File,
    ): Array<Entry> =
        ZipFile(file).use { zip ->
            val resolver = Validators(zip, zip.translations(project))
            val entries = mutableListOf<Entry>()
            for (entry in zip.entries()) {
                if (!entry.name.endsWith(".class")) continue
                val bytes = zip.getInputStream(entry).use { it.readBytes() }
                val model = ClassFile.of().parse(bytes)
                val path = entry.name.removeSuffix(".class")
                val constants = model.enumOptions()
                val hasDescription =
                    model.methods().any { method ->
                        val name = method.methodName()
                        name.equalsString("description") || name.equalsString("errorMessage")
                    }
                val text = if (hasDescription) resolver.lookup(path) else null
                if (text != null || constants.isNotEmpty()) {
                    entries.add(Entry(path, text, constants))
                }
            }
            entries.toTypedArray()
        }
}
