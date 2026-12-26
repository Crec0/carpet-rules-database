package dev.crec.generator.processor

import dev.crec.generator.config.CarpetExtension
import dev.crec.generator.moshi
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor
import java.util.zip.ZipFile

private fun flatten(
    node: Any?,
    key: String = "",
    result: MutableMap<String, String> = linkedMapOf(),
): Map<String, String> {
    fun child(
        k: Any?,
        v: Any?,
    ) {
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
internal fun readTranslations(text: String): Map<String, Any?> =
    buildMap {
        com.squareup.moshi.JsonReader.of(okio.Buffer().writeUtf8(text.removePrefix("\uFEFF"))).use { reader ->
            reader.isLenient = true
            reader.beginObject()
            while (reader.hasNext()) {
                val key = reader.nextName()
                if (key.startsWith("//")) {
                    reader.skipValue()
                } else {
                    put(key, json.fromJson(reader))
                }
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

    fun matches(name: String): Boolean {
        if (!name.startsWith(prefix)) return false
        if (language == "en_US" && name == configured) return true
        if (name.locale() != language) return false

        val parent = name.substringBeforeLast('/')
        if (language == "en_US" || "/lang/" in name || parent == directory) return true

        val extension = name.substringAfterLast('.')
        return getEntry("$parent/en_us.$extension") != null
    }

    // Read the configured directory last so it overrides generic translations.
    val candidates = entries().asSequence().filter { matches(it.name) }
    val files = candidates.sortedBy { it.name.substringBeforeLast('/') == directory }
    return buildMap {
        for (file in files) {
            try {
                require(file.size in 0..8L * 1024 * 1024) { "Oversized translation file" }
                val text = getInputStream(file).bufferedReader().use { it.readText() }
                val data =
                    if (file.name.substringAfterLast('.') in setOf("json", "json5")) {
                        readTranslations(text)
                    } else {
                        Yaml(SafeConstructor(LoaderOptions())).load<Any>(text)
                    }
                putAll(flatten(data).filterValues { it.isNotBlank() })
            } catch (e: Exception) {
                if (language == "en_US") {
                    throw e
                }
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

internal fun Map<String, String>.ruleRoot(
    configured: String?,
    name: String,
): String? {
    val roots = listOfNotNull(configured, "carpet.rule", "rule").map { "$it.$name" }
    val exact = roots.firstOrNull { "$it.desc" in this }
    if (exact != null) return exact

    val description = keys.firstOrNull { it.endsWith(".rule.$name.desc") }
    if (description != null) {
        return description.removeSuffix(".desc")
    }

    // Some rules only have extras or validator text.
    for (root in roots) {
        if (keys.any { it.startsWith("$root.") }) {
            return root
        }
    }
    val key = keys.firstOrNull { ".rule.$name." in it } ?: return null
    return key.substringBefore(".rule.$name.") + ".rule.$name"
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
    val languages = sortedSetOf<String>()
    for (entry in entries()) {
        if (!entry.name.startsWith(prefix)) continue
        val code = entry.name.locale() ?: continue
        if (code != "en_US") {
            languages.add(code)
        }
    }
    if (languages.isEmpty()) return rules
    val variants = rules.map { mutableListOf<RuleTranslation>() }
    val englishKeys = english.keys.groupBy { english.getValue(it) }
    val englishExtras = english.extraKeys()
    val prefixes = listOfNotNull(project.rulesRoot, "carpet.rule", "rule")
    for (language in languages) {
        val lang = translations(project, prefix, language)
        if (lang.isEmpty()) continue
        val translatedExtras = lang.extraKeys()
        val roots =
            lang.keys.mapTo(linkedSetOf()) { key ->
                val base = key.substringBefore(".extra.").substringBefore(".additional.")
                base.substringBeforeLastIfField()
            }
        for ((index, rule) in rules.withIndex()) {
            val nameKey = englishKeys[rule.name]?.singleOrNull { it.endsWith(".name") }
            val id = nameKey?.removeSuffix(".name")?.substringAfterLast('.') ?: rule.name
            val candidates = prefixes.map { "$it.$id" }
            val root =
                candidates.firstOrNull { it in roots } ?: roots.firstOrNull { it.endsWith(".rule.$id") }

            val name = lang["$root.name"]?.takeUnless { it == rule.name }
            val desc = lang["$root.desc"]?.takeUnless { it == rule.description }
            // The jar parser includes the scalar additional note in extras.
            val additional = "$root.additional"
            val note = english[additional]?.takeIf { it in rule.extras }
            val keys = translatedExtras[root].orEmpty()
            val extras =
                when {
                    keys.isNotEmpty() -> {
                        extraLines(english, lang, englishExtras[root].orEmpty(), keys) +
                            listOfNotNull(note?.let { lang[additional] ?: it })
                    }

                    note != null && additional in lang -> {
                        rule.extras.map { if (it == note) lang.getValue(additional) else it }
                    }

                    else -> {
                        null
                    }
                }?.takeUnless { it == rule.extras }
            val validators = translatedValidators(rule, root, englishKeys, english, lang)
            if (name == null && desc == null && extras == null && validators == null) continue

            variants[index].add(
                RuleTranslation(
                    language,
                    name = name,
                    description = desc,
                    extras = extras,
                    validators = validators,
                ),
            )
        }
    }
    return rules.mapIndexed { i, rule -> rule.copy(translations = variants[i]) }
}

private fun translatedValidators(
    rule: Rule,
    root: String?,
    englishKeys: Map<String, List<String>>,
    english: Map<String, String>,
    lang: Map<String, String>,
): List<String>? {
    val result = mutableListOf<String>()
    val additional = "$root.additional"
    for (value in rule.validators) {
        val keys = englishKeys[value].orEmpty()
        val key = keys.firstOrNull { it.startsWith(additional) } ?: keys.singleOrNull()
        result.add(lang[key] ?: value)
    }
    if (root != null) {
        val extraKeys =
            lang.keys.filter { key ->
                val forRule = key == additional || key.startsWith("$additional.")
                forRule && key !in english
            }
        for (key in extraKeys.sortedBy { it.substringAfterLast('.').toIntOrNull() }) {
            result.add(lang.getValue(key))
        }
    }
    return result.takeUnless { it == rule.validators }
}

private fun String.substringBeforeLastIfField() =
    when (substringAfterLast('.')) {
        "name",
        "desc",
        "extra",
        "additional",
        -> substringBeforeLast('.')

        else -> this
    }
