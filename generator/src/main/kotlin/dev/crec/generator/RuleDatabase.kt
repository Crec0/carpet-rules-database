package dev.crec.generator

import dev.crec.generator.processor.Rule
import dev.crec.generator.processor.RuleTranslation
import dev.crec.generator.processor.ruleType
import dev.crec.generator.providers.ReleaseAsset
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import okio.buffer
import okio.source

data class Publication(
    val minecraft: List<String>,
    val url: String?,
    val version: String,
    val published: String? = null,
    @Transient val translations: List<RuleTranslation> = emptyList(),
)

data class SourceReference(val url: String, val revision: String, val minecraft: List<String>)

fun ReleaseAsset.publication() = Publication(minecraft, publicationUrl, version, published.ifBlank { null })

/** A replacement file is installed only after a complete, different result is available. */
fun File.writeIfChanged(text: String): Boolean {
    val target = absoluteFile
    target.parentFile.mkdirs()
    val temp = File.createTempFile("generator-", ".tmp", target.parentFile)
    try {
        temp.writeText(text)
        if (target.exists() && Files.mismatch(temp.toPath(), target.toPath()) == -1L) return false
        Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        return true
    } finally {
        temp.delete()
    }
}

class RuleDatabase {
    private val projects = linkedMapOf<String, MutableMap<Rule, MutableSet<Publication>>>()
    private val sources = mutableMapOf<String, SourceReference>()
    private val sourceAdapter = moshi.adapter(SourceReference::class.java)
    private val ruleAdapter = moshi.adapter(Rule::class.java).serializeNulls()
    private val publicationAdapter = moshi.adapter(Publication::class.java)
    private val json = moshi.adapter(Any::class.java).serializeNulls()
    private var original: File? = null
    private var modified = false

    fun source(repo: String) = sources[repo]

    fun hasPublications(repo: String) = repo in projects && repo !in sources

    fun replaceSource(repo: String, reference: SourceReference, rules: List<Rule>) {
        require(!hasPublications(repo)) { "Cannot overwrite published rules with source results" }
        require(rules.isNotEmpty()) { "No Java rules found in $repo" }
        sources[repo] = reference
        projects[repo] =
            rules.associateTo(linkedMapOf()) { it.copy(type = ruleType(it.type)) to linkedSetOf() }
        modified = true
    }

    fun add(repo: String, rule: Rule, publication: Publication) {
        val rows = projects.getOrPut(repo) { linkedMapOf() }
        // Keep the English identity stable when translations change between releases.
        val key = rule.copy(type = ruleType(rule.type), translations = emptyList())
        val link =
            if (rule.translations.isEmpty()) publication
            else
                publication.copy(
                    translations =
                        rule.translations.filter { text ->
                            text.minecraft.isEmpty() || text.minecraft.any { it in publication.minecraft }
                        }
                )
        if (rows.getOrPut(key) { linkedSetOf() }.add(link)) modified = true
    }

    fun has(repo: String, asset: ReleaseAsset): Boolean {
        val games =
            projects[repo]
                ?.values
                ?.asSequence()
                ?.flatten()
                ?.filter { it.url == asset.publicationUrl && it.version == asset.version }
                ?.flatMap { it.minecraft }
                ?.toSet()
                .orEmpty()
        return games.containsAll(asset.minecraft)
    }

    /** Refresh metadata for known artifacts without opening the jar again. */
    fun refreshPublished(repo: String, assets: List<ReleaseAsset>) {
        val dates =
            assets
                .filter { it.published.isNotBlank() }
                .associate { (it.publicationUrl to it.version) to it.published }
        for (links in projects[repo]?.values.orEmpty()) {
            val updates = links.mapNotNull { link ->
                val date = dates[link.url to link.version] ?: return@mapNotNull null
                if (date == link.published) null else link to link.copy(published = date)
            }
            if (updates.isEmpty()) continue
            for ((old, updated) in updates) {
                links.remove(old)
                links.add(updated)
            }
            modified = true
        }
    }

    /** Drop withdrawn game claims only after a complete, nonempty provider listing. */
    fun retainGames(repo: String, supported: Set<String>) {
        val rows = projects[repo] ?: return
        if (supported.isEmpty()) return
        val iterator = rows.iterator()
        while (iterator.hasNext()) {
            val publications = iterator.next().value
            val changed = publications.filter { release -> release.minecraft.any { it !in supported } }
            if (changed.isEmpty()) continue
            modified = true
            for (publication in changed) {
                publications.remove(publication)
                val keep = publication.minecraft.filter { it in supported }
                if (keep.isNotEmpty()) publications.add(publication.copy(minecraft = keep))
            }
            if (publications.isEmpty()) iterator.remove()
        }
        if (rows.isEmpty()) projects.remove(repo)
    }

    /** Replace complete game slices so rules removed by a new release disappear too. */
    fun replace(repo: String, parsed: Map<ReleaseAsset, List<Rule>>) {
        val updates = parsed.filterValues { it.isNotEmpty() }
        if (updates.isEmpty()) return
        sources.remove(repo)
        val games = updates.keys.flatMapTo(hashSetOf()) { it.minecraft }
        val old = projects.remove(repo).orEmpty()
        for ((rule, publications) in old) for (publication in publications) {
            val remaining = publication.minecraft - games
            if (remaining.isNotEmpty()) add(repo, rule, publication.copy(minecraft = remaining))
        }
        for ((asset, rows) in updates) for (rule in rows) add(repo, rule, asset.publication())
        modified = true
    }

    fun restore(file: File) {
        var migrated = false
        file.source().buffer().use { source ->
            val reader = com.squareup.moshi.JsonReader.of(source)
            reader.beginArray()
            while (reader.hasNext()) {
                val row = json.fromJson(reader) as Map<*, *>
                val stored = requireNotNull(ruleAdapter.fromJsonValue(row))
                val rule = stored.copy(type = ruleType(stored.type))
                if (rule.type != stored.type) migrated = true
                val repo = row["repo"] as String
                row["source"]?.let { source ->
                    sources[repo] = requireNotNull(sourceAdapter.fromJsonValue(source))
                    projects.getOrPut(repo) { linkedMapOf() }[rule] = linkedSetOf()
                }
                for (item in row["releases"] as List<*>) {
                    add(repo, rule, requireNotNull(publicationAdapter.fromJsonValue(item)))
                }
            }
            reader.endArray()
        }
        original = file.canonicalFile
        modified = migrated
    }

    fun save(file: File): Boolean {
        if (!modified && original == file.canonicalFile) return false
        check(projects.isNotEmpty()) { "Refusing to write an empty database" }
        val rows =
            projects.toSortedMap().flatMap { (repo, rules) ->
                rules
                    .map { (rule, releases) ->
                        val row = (ruleAdapter.toJsonValue(rule) as Map<*, *>) - "translations"
                        val variants = linkedMapOf<RuleTranslation, MutableSet<String>>()
                        for (release in releases) for (text in release.translations) {
                            val games =
                                release.minecraft.filter { text.minecraft.isEmpty() || it in text.minecraft }
                            if (games.isNotEmpty() || release.minecraft.isEmpty())
                                variants
                                    .getOrPut(text.copy(minecraft = emptyList())) { sortedSetOf() }
                                    .addAll(games)
                        }
                        val translations =
                            rule.translations +
                                variants.map { (text, games) -> text.copy(minecraft = games.toList()) }
                        val links =
                            releases
                                .groupBy { it.url to it.version }
                                .map { (_, group) ->
                                    group
                                        .first()
                                        .copy(minecraft = group.flatMap { it.minecraft }.distinct().sorted())
                                }
                                .sortedWith(compareBy({ it.url }, { it.version }))
                        val result =
                            row +
                                mapOf("repo" to repo, "releases" to links) +
                                if (translations.isEmpty()) emptyMap()
                                else
                                    mapOf(
                                        "translations" to
                                            translations.sortedWith(
                                                compareBy({ it.language }, { it.minecraft.firstOrNull() })
                                            )
                                    )
                        val source = sources[repo]
                        json.toJson(
                            if (source == null) result
                            else result + ("source" to sourceAdapter.toJsonValue(source))
                        )
                    }
                    .sorted()
            }
        val changed = file.writeIfChanged(rows.joinToString(",\n", "[", "]"))
        modified = false
        original = file.canonicalFile
        return changed
    }
}
