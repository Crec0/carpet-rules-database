package dev.crec.generator.processor

import dev.crec.generator.config.CarpetExtension
import dev.crec.generator.providers.compatible
import dev.crec.generator.providers.fabricRequirements
import java.io.File
import java.util.*
import java.util.zip.ZipFile

internal data class SourceRules(val minecraft: List<String>, val rules: List<Rule>)

internal fun parseSourceArchive(
    project: CarpetExtension,
    file: File,
    games: Set<String>,
    libraries: ValidatorLibraries = ValidatorLibraries(),
): SourceRules =
    ZipFile(file).use { zip ->
        // Never unpack repository paths or run Gradle. Keep each module's metadata with its own sources.
        val paths = zip.entries().asSequence().map { it.name }.toList()
        val java = "src/main/java/"
        val modules = paths.filter { it.endsWith(".java") && java in it }.groupBy { it.substringBefore(java) }
        val results = mutableListOf<SourceRules>()
        var budget = 32L * 1024 * 1024
        fun read(path: String): String? {
            val entry = zip.getEntry(path) ?: return null
            require(entry.size in 0..budget) { "Source files exceed size limit" }
            budget -= entry.size
            return zip.getInputStream(entry).bufferedReader().use { it.readText() }.removePrefix("\uFEFF")
        }
        for ((module, files) in modules) {
            val resources = module + "src/main/resources/"
            val relative = files.associateBy { it.removePrefix(module + java) }
            if (
                relative.keys.none {
                    it.endsWith(
                        "Settings.java",
                        true,
                    ) || it.removeSuffix(".java") in project.settingsFiles
                }
            )
                continue
            val props = Properties()
            val root = module.substringBefore('/').takeIf { module.isNotEmpty() }?.plus("/").orEmpty()
            for (dir in listOf(root, module).distinct()) {
                read(dir + "gradle.properties")?.let { props.load(it.reader()) }
            }
            val requirements = read(resources + "fabric.mod.json")?.let(::fabricRequirements).orEmpty()
            val placeholder = Regex("""\$\{([\w.-]+)}""")
            val resolved =
                requirements
                    .map { spec ->
                        placeholder.replace(spec) { props.getProperty(it.groupValues[1]) ?: it.value }
                    }
                    .filterNot { placeholder.containsMatchIn(it) }
            val versions = compatible(resolved, games)
            val lang = zip.translations(project, resources)
            val rules =
                parseJavaSources(
                    project,
                    relative.mapValues { requireNotNull(read(it.value)) },
                    lang,
                    libraries.common(versions),
                    libraries.commonEnums(versions),
                )
            if (rules.isNotEmpty())
                results += SourceRules(versions, zip.localize(project, rules, lang, resources))
        }
        require(results.size == 1) {
            if (results.isEmpty()) "No Java rules found for ${project.repo}"
            else
                "Multiple source modules contain rules for ${project.repo}. Cannot assign one compatibility list"
        }
        results.single()
    }
