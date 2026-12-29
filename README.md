# Carpet Rules Database

[Carpet Rules](https://carpet-rules.crec.dev/) indexes rules from Fabric Carpet and its extensions. Search by rule name or description and filter by Minecraft version to compare defaults, accepted values, and compatible mod releases.

The [daily scan](.github/workflows/update_rules.yml) reads compiled classes and translations from published JARs without executing mod code. For each stable Minecraft version, it selects the newest compatible stable release of each mod.

Rules with the same project name and rule name share a card. The card shows the newest definition matching your filters. **View Other Variants** shows how the rule differs across releases.

<a name="catalog"></a>

## Add your extension

Add one `[[carpet-extension]]` table to [`data/repos.toml`](data/repos.toml). If the project already has an entry, update it in place. To request an addition instead, [open a mod request](https://github.com/Crec0/carpet-rules-database/issues/new?template=add-mod.yml) with the public repository and release URLs. Use `Source only` for unpublished mods.

### Published mods

Use `repository` for the source code and `jar-publisher` for the service that hosts the JARs. Prefer Modrinth if you publish on multiple platforms.

For example, Carpet Extra hosts its source on GitHub and publishes on Modrinth.

```toml
[[carpet-extension]]
display-name = "Carpet Extra"
repository = "gnembon/carpet-extra"
jar-publisher = "modrinth"
project-id = "VX3TgwQh"
settings-files = ["carpetextra/CarpetExtraSettings"]
lang-file-path = "carpet-extra/lang/en_us.json"
```

The first four fields are required for Modrinth and CurseForge. For GitHub, GitLab, or Codeberg releases, `project-id` defaults to `repository`.

We recommend specifying `settings-files` and, if your mod ships translations, `lang-file-path`. Derive both from the paths **inside the JAR**.

| JAR entry | Catalog setting |
| --- | --- |
| `carpetextra/CarpetExtraSettings.class` | `settings-files = ["carpetextra/CarpetExtraSettings"]` |
| `assets/carpet-extra/lang/en_us.json` | `lang-file-path = "carpet-extra/lang/en_us.json"` |

If settings classes moved between releases, include both paths. For example, Carpet Fixes uses `settings-files = ["carpetfixes/CarpetFixesSettings", "carpetfixes/CFSettings"]`.

### Unpublished Java mods

Set `jar-publisher` to the Git host and enable `source-fallback`.

```toml
[[carpet-extension]]
display-name = "AlligatorZone Carpet Addon"
repository = "CrazyHPi/Az-Carpet-Addon"
jar-publisher = "github"
source-fallback = true
settings-files = ["azcarpetaddon/AzCarpetAddonSettings"]
```

The [source parser](generator/README.md#unpublished-java-projects) reads annotated fields under `src/main/java` on the default branch. It runs only when the release lookup succeeds, returns no releases, and the project has no published rules in the database.

The first published release with parsed rules replaces the source results. RuleFactory builders require a JAR.

### Verify the catalog entry

Run the Gradle wrapper from `generator/` with JDK 26. On Windows, replace `bash gradlew` with `.\gradlew.bat`.

1. Validate the catalog locally.

   ```sh
   bash gradlew run --args="--validate"
   ```

   The generator reports the number of valid projects or identifies the invalid entry. This checks the configuration without contacting publishers.

2. Preview a scan using your `repository` or `project-id`. This example scans up to two new Carpet Extra releases in a separate output directory.

   ```sh
   bash gradlew run --args="--project=gnembon/carpet-extra --limit=2 --output=build/preview/parsed_data.json"
   ```

3. Inspect `build/preview/parsed_data.json` for a known rule. Check its `type`, `value`, and `releases[].minecraft` against the mod. For source scans, check `source.minecraft` instead.

   For example, the [checked-in data](data/parsed_data.json) lists `accurateBlockPlacement` in Carpet Extra as a `boolean` with a default of `false`.

The generator resumes previous scans. To retest a changed parser setting against the same release, use a fresh output directory. You can also [scan local JARs](CONTRIBUTING.md#preview-a-scan).

Include the TOML changes in your pull request against `main`. The scheduled scan updates the generated JSON after the merge.

## Extension settings

Use these fields inside `[[carpet-extension]]`. Repository paths must be unique across the catalog. Project IDs must be unique within each publisher.

| Field | When to include it | Accepted value or default |
| --- | --- | --- |
| `display-name` | Required | The project name to display on rule cards. |
| `repository` | Required | The source path in `owner/repository` form. GitLab also accepts `group/subgroup/repository`. |
| `jar-publisher` | Required | `"modrinth"`, `"curseforge"`, `"github"`, `"gitlab"`, or `"codeberg"`. |
| `project-id` | Required for Modrinth and CurseForge | A Modrinth ID or slug, or a quoted positive CurseForge project number. Git hosts default to `repository` and accept a separate release repository path. |
| `settings-files` | Recommended for all extensions | List case-sensitive class paths without file extensions. The scanner automatically finds classes ending in `Settings`. List other names explicitly, including old paths. For RuleFactory, include every class that defines rules. |
| `lang-file-path` | Recommended for translations | One English file relative to `assets/`. The scanner detects standard `en_us` files and gives the configured directory priority. Supported formats are `.json`, `.json5`, `.yaml`, and `.yml`. |
| `repository-host` | Optional for Modrinth and CurseForge unless scanning source | Source links default to GitHub. Set `"gitlab"` or `"codeberg"` for other hosts. For source scans, specify the host even for `"github"`. Git releases already identify the host. |
| `source-fallback` | Required for source scans | `true` enables Java source scans. Defaults to `false`. |
| `parser` | Required for RuleFactory builders | `"rulefactory"` reads `RuleFactory.of` and `RuleFactory.create` calls in addition to annotations. Defaults to `"annotations"`. |
| `rule-annotation-overrides` | If the scanner misses a custom annotation | List simple names without `@`. For example, `["Setting"]` gives `@Setting` priority over `@Rule`. |
| `rules-root` | If the scanner misses translation keys | Use the prefix before the rule name. For `example.settings.fastCrafting.desc`, set `rules-root = "example.settings"`. |

The [generator examples](generator/README.md#optional-settings) show how to handle renamed classes, RuleFactory, and separate source hosts.

## Supply choices for custom types

If your mod determines a custom type's choices only at runtime, add them to [`data/rule-options.toml`](data/rule-options.toml). The website fills in missing choices and keeps any choices the scanner found.

For example, suppose your extension defines a `PlacementMode` type that accepts exactly three values. Replace the sample repository with your `repository` from `repos.toml`.

```toml
[[options]]
type = "PlacementMode"
required = ["vanilla", "client", "server"]
whitelist = ["owner/my-extension"]
```

Use `required` for the complete set of accepted values or `suggested` for examples. To override the displayed default, set `default = "vanilla"` with or without a list of choices. Use `name` and `whitelist` to limit the override to one rule and project. See [manual rule options](frontend/README.md#manual-rule-options) for matching and exclusions.

If you edit `rule-options.toml`, [run the frontend checks for manual options](CONTRIBUTING.md#check-manual-rule-options). The frontend applies these choices at build time, so they do not appear in the generator output.

## Troubleshooting

| Problem | What to check |
| --- | --- |
| Validation reports a duplicate repository or project ID | Update the existing entry. Keep paths from older releases in the same `settings-files` list. |
| Validation passes but a rule is missing | Check the class path, capitalization, parser, and annotation name. A JAR path such as `example/Rules.class` becomes `"example/Rules"`. |
| A Minecraft version is missing | Check the release's Minecraft tags on Modrinth or CurseForge. For Git releases, check the Minecraft dependency in `fabric.mod.json`. The scanner ignores snapshots and never infers compatibility from filenames. |
| A description or translation is missing | Check the English file path and the key prefix. Missing translations fall back to `en_US`. |

[Report a problem](https://github.com/Crec0/carpet-rules-database/issues/new?template=report-issue.yml) with the mod and Minecraft versions, the affected rule link, and what you expected.

For code changes, see [Contributing](CONTRIBUTING.md). To host your own copy, review the [site settings](frontend/README.md#site-settings).
