package dev.crec.generator.config

enum class PublicationSource(
    val gitHost: Boolean,
) {
    MODRINTH(false),
    CURSEFORGE(false),
    GITHUB(true),
    GITLAB(true),
    CODEBERG(true),
}
