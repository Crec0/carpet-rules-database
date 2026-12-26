package dev.crec.generator.config

data class CarpetExtension(
    val name: String,
    val source: PublicationSource,
    val repo: String = "",
    val projectId: String = repo,
    val parser: String = "annotations",
    val isBaseMod: Boolean = false,
    val annotations: List<String> = emptyList(),
    val settingsFiles: List<String> = emptyList(),
    val langFilePath: String? = null,
    val rulesRoot: String? = null,
    val sourceFallback: Boolean = false,
    val repositoryHost: PublicationSource? = source.takeIf { it.gitHost },
) {
    internal fun <T> ruleAnnotation(
        candidates: List<T>,
        simpleName: (T) -> String,
    ): T? {
        // Explicit overrides take priority even when a standard annotation appears first.
        val configured = candidates.firstOrNull { simpleName(it) in annotations }
        if (configured != null) return configured

        val standard = candidates.firstOrNull { simpleName(it) == "Rule" }
        return standard ?: candidates.firstOrNull { simpleName(it).endsWith("Rule") }
    }

    fun isSettings(path: String) = path.endsWith("Settings", true) || path in settingsFiles
}
