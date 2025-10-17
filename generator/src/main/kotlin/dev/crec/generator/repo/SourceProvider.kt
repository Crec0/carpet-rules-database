package dev.crec.generator.repo

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class SourceProvider {
    @SerialName("modrinth")
    MODRINTH,

    @SerialName("curseforge")
    CURSEFORGE,

    @SerialName("github")
    GITHUB
}
