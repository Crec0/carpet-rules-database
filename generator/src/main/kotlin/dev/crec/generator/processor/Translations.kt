package dev.crec.generator.processor

import dev.crec.generator.config.CarpetExtension
import dev.crec.generator.moshi
import java.util.zip.ZipFile
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor

private fun flatten(
    node: Any?,
    key: String = "",
    result: MutableMap<String, String> = linkedMapOf(),
): Map<String, String> {
    fun child(k: Any?, v: Any?) {
        flatten(v, if (key.isEmpty()) "$k" else "$key.$k", result)
    }
    when (node) {
        is Map<*, *> -> node.forEach { (k, v) -> child(k, v) }
        is List<*> -> node.forEachIndexed { i, v -> child(i, v) }
        null -> Unit
        else -> result[key] = node.toString()
    }
    return result
}

internal val json = moshi.adapter(Any::class.java).lenient()

// Older language files repeat comment keys such as "// Rules". Read the top-level
// object as a stream so those comments do not invalidate unrelated translations.
internal fun readTranslations(text: String): Map<String, Any?> = buildMap {
    com.squareup.moshi.JsonReader.of(okio.Buffer().writeUtf8(text.removePrefix("\uFEFF"))).use { reader ->
        reader.isLenient = true
        reader.beginObject()
        while (reader.hasNext()) {
            val key = reader.nextName()
            if (key.startsWith("//")) reader.skipValue() else put(key, json.fromJson(reader))
        }
        reader.endObject()
    }
}

private val localeFile = Regex("""([a-zA-Z]{2,4})[_-]([a-zA-Z0-9]{2,6})\.(json5?|ya?ml)""")

private fun String.locale(): String? {
    val match = localeFile.matchEntire(substringAfterLast('/')) ?: return null
    return match.groupValues[1].lowercase() + "_" + match.groupValues[2].uppercase()
}

internal fun ZipFile.translations(
    ext: CarpetExtension,
    prefix: String = "",
    language: String = "en_US",
): Map<String, String> {
    val configured = ext.langFilePath?.let { prefix + "assets/" + it.removePrefix("assets/") }
    val directory = configured?.substringBeforeLast('/')
    val files =
        entries()
            .asSequence()
            .filter {
                if (!it.name.startsWith(prefix)) return@filter false
                (language == "en_US" && it.name == configured) ||
                    (it.name.locale() == language &&
                        (language == "en_US" ||
                            "/lang/" in it.name ||
                            it.name.substringBeforeLast('/') == directory ||
                            getEntry(
                                it.name.substringBeforeLast('/') + "/en_us." + it.name.substringAfterLast('.')
                            ) != null))
            }
            .sortedBy { it.name.substringBeforeLast('/') == directory }
    return buildMap {
        for (file in files) {
            try {
                require(file.size in 0..8L * 1024 * 1024) { "Oversized translation file" }
                val text = getInputStream(file).bufferedReader().use { it.readText() }
                val data =
                    if (file.name.substringAfterLast('.') in setOf("json", "json5")) readTranslations(text)
                    else Yaml(SafeConstructor(LoaderOptions())).load<Any>(text)
                putAll(flatten(data).filterValues { it.isNotBlank() })
            } catch (e: Exception) {
                if (language == "en_US") throw e
                System.err.println("Skipping ${file.name}: ${e.message}")
            }
        }
    }
}

data class RuleTranslation(
    val language: String,
    val minecraft: List<String> = emptyList(),
    val name: String? = null,
    val description: String? = null,
    val extras: List<String>? = null,
    val validators: List<String>? = null,
)

internal fun Map<String, String>.ruleRoot(configured: String?, name: String): String? {
    val roots = listOfNotNull(configured, "carpet.rule", "rule").map { "$it.$name" }
    return roots.firstOrNull { "$it.desc" in this }
        ?: keys.firstOrNull { it.endsWith(".rule.$name.desc") }?.removeSuffix(".desc")
        ?: roots.firstOrNull { root -> keys.any { it.startsWith("$root.") } }
        ?: keys
            .firstOrNull { ".rule.$name." in it }
            ?.substringBefore(".rule.$name.")
            ?.let { "$it.rule.$name" }
}

internal fun Map<String, String>.numbered(prefix: String) =
    keys
        .filter { it.startsWith("$prefix.") }
        .sortedBy { it.substringAfterLast('.').toIntOrNull() }
        .map { getValue(it) }

private fun Map<String, String>.extraKeys() =
    keys
        .asSequence()
        .filter { it.endsWith(".extra") || ".extra." in it }
        .groupBy { it.substringBefore(".extra.").removeSuffix(".extra") }

private fun extraLines(
    english: Map<String, String>,
    lang: Map<String, String>,
    englishKeys: List<String>,
    localizedKeys: List<String>,
): List<String> {
    // Annotation text has no language keys. A locale may reflow several such
    // lines into a single note, so replace the block rather than appending it.
    // Some mods also switch between zero- and one-based lists across locales.
    val keys =
        when {
            englishKeys.size == localizedKeys.size ||
                localizedKeys.any { it.endsWith(".extra") } ||
                englishKeys.any { it.endsWith(".extra") } -> localizedKeys
            else -> englishKeys union localizedKeys
        }
    return keys.sortedBy { it.substringAfterLast('.').toIntOrNull() }.map { lang[it] ?: english.getValue(it) }
}

internal fun ZipFile.localize(
    project: CarpetExtension,
    rules: List<Rule>,
    english: Map<String, String>,
    prefix: String = "",
): List<Rule> {
    val languages =
        entries()
            .asSequence()
            .filter { it.name.startsWith(prefix) }
            .mapNotNull { it.name.locale() }
            .filter { it != "en_US" }
            .toSortedSet()
    if (languages.isEmpty()) return rules
    val variants = rules.map { mutableListOf<RuleTranslation>() }
    val englishKeys = english.keys.groupBy { english[it] }
    val englishExtras = english.extraKeys()
    for (language in languages) {
        val lang = translations(project, prefix, language)
        if (lang.isEmpty()) continue
        val translatedExtras = lang.extraKeys()
        val roots =
            lang.keys
                .map {
                    it.substringBefore(".extra.").substringBefore(".additional.").substringBeforeLastIfField()
                }
                .toSet()
        for ((index, rule) in rules.withIndex()) {
            val id =
                englishKeys[rule.name]
                    ?.singleOrNull { it.endsWith(".name") }
                    ?.removeSuffix(".name")
                    ?.substringAfterLast('.') ?: rule.name
            val root =
                listOfNotNull(project.rulesRoot, "carpet.rule", "rule")
                    .map { "$it.$id" }
                    .firstOrNull { it in roots } ?: roots.firstOrNull { it.endsWith(".rule.$id") }

            fun translatedValidators(): List<String>? {
                val result =
                    rule.validators
                        .map { value ->
                            val keys = englishKeys[value].orEmpty()
                            val key =
                                keys.firstOrNull { it.startsWith("$root.additional") } ?: keys.singleOrNull()
                            lang[key] ?: value
                        }
                        .toMutableList()
                if (root != null) {
                    lang.keys
                        .filter {
                            (it == "$root.additional" || it.startsWith("$root.additional.")) && it !in english
                        }
                        .sortedBy { it.substringAfterLast('.').toIntOrNull() }
                        .forEach { result.add(lang.getValue(it)) }
                }
                return result.takeUnless { it == rule.validators }
            }

            val name = lang["$root.name"]?.takeUnless { it == rule.name }
            val desc = lang["$root.desc"]?.takeUnless { it == rule.description }
            // The jar parser includes the scalar additional note in extras.
            val additional = "$root.additional"
            val note = english[additional]?.takeIf { it in rule.extras }
            val keys = translatedExtras[root].orEmpty()
            val extras =
                when {
                    keys.isNotEmpty() ->
                        extraLines(english, lang, englishExtras[root].orEmpty(), keys) +
                            listOfNotNull(note?.let { lang[additional] ?: it })

                    note != null && additional in lang ->
                        rule.extras.map { if (it == note) lang.getValue(additional) else it }
                    else -> null
                }?.takeUnless { it == rule.extras }
            val validators = translatedValidators()
            if (name != null || desc != null || extras != null || validators != null)
                variants[index].add(
                    RuleTranslation(
                        language,
                        name = name,
                        description = desc,
                        extras = extras,
                        validators = validators,
                    )
                )
        }
    }
    return rules.mapIndexed { i, rule -> rule.copy(translations = variants[i]) }
}

private fun String.substringBeforeLastIfField() =
    when (substringAfterLast('.')) {
        "name",
        "desc",
        "extra",
        "additional" -> substringBeforeLast('.')
        else -> this
    }
