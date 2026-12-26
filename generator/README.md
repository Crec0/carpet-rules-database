# Carpet Rules generator

The generator reads Fabric JARs and Java source without running mod code. See [Extension settings](../README.md#extension-settings) for all catalog fields or [Preview a scan](../CONTRIBUTING.md#preview-a-scan) for local commands.

## Project catalog

[`data/repos.toml`](../data/repos.toml) contains one `[carpet]` entry for the base mod and a `[[carpet-extension]]` entry for each extension. The generator scans the base mod first. Extensions can use its validator descriptions and enum constants for matching Minecraft versions.

```toml
[carpet]
display-name = "Carpet"
repository = "gnembon/fabric-carpet"
jar-publisher = "modrinth"
project-id = "TQTTVgYE"
settings-files = ["carpet/CarpetSettings"]
```

The default catalog already includes this entry. A custom catalog can contain just the base mod or just extensions.

### Optional settings

Carpet Igny Addition defines rules with RuleFactory. The last three fields select the parser, identify the settings class, and locate the English translations.

```toml
[[carpet-extension]]
display-name = "Carpet Igny Addition"
repository = "liuyuexiaoyu1/Carpet-Igny-Addition"
jar-publisher = "modrinth"
project-id = "7PCm6yD1"

parser = "rulefactory"
settings-files = ["com/liuyue/igny/IGNYSettings"]
lang-file-path = "carpet-igny-addition/lang/en_us.json"
```

For RuleFactory, `settings-files` limits which classes the scanner checks for builders. If a class moved or changed names, the same entry can cover old and new releases. Carpet Fixes lists both class paths.

```toml
settings-files = ["carpetfixes/CarpetFixesSettings", "carpetfixes/CFSettings"]
```

### Unpublished Java projects

The Anvil Crush entry lists Modrinth for releases and GitLab for source code. The last two fields allow the generator to check GitLab when Modrinth returns an empty release list.

```toml
[[carpet-extension]]
display-name = "Anvil Crush"
repository = "Ma_124/mc-anvil-crush"
jar-publisher = "modrinth"
project-id = "bz2FsRmv"
repository-host = "gitlab"
source-fallback = true
```

The generator checks the default branch only when the database has no published rules for the project. A failed request, incompatible release, or parsing error never triggers a source scan. The first release with parsed rules replaces the source results.

The parser reads annotated fields under `src/main/java` and translations under `src/main/resources`. It gets Minecraft compatibility from `fabric.mod.json` and resolves simple placeholders from `gradle.properties`. RuleFactory builders require a JAR.

## Command-line options

The Gradle `run` task takes arguments through `--args`. Paths are relative to `generator/`. All flags are optional.

| Argument | Effect |
| --- | --- |
| `--validate` | Checks the catalog and exits before any network requests. |
| `--config=path` | Reads a catalog instead of `../data/repos.toml`. |
| `--project=ID` | Selects a project by `project-id` or `repository`. Online scans include all projects by default. |
| `--limit=N` | Parses up to `N` new or changed releases per project. Defaults to `5`. Minimum `1`. |
| `--scan-limit=N` | Checks up to `N` unseen JARs per Git project for compatibility. Defaults to `--limit`. Zero uses only saved records. |
| `--output=path` | Sets the output file. Online scans default to `../data/parsed_data.json` and local JARs to `build/local.json`. |
| `--resume=path` | Starts an online scan from this database. Otherwise the generator resumes from the output file if it exists. |
| `--report=path` | Overrides `versions.json` beside the output file. |
| `--scans=path` | Overrides `scans.json` beside the output file. |

Passing JAR paths starts a local scan. Exactly one project must match. Local scans keep the input files and start a new database without publication links, dates, or Minecraft version tags.

## Release selection and saved state

For each stable Minecraft version, the generator selects the newest compatible stable mod release. Modrinth and CurseForge supply version tags. For Git hosts, the scanner reads Fabric dependency constraints from the JARs. It never guesses compatibility from filenames.

Online scans keep three files together.

| File | Contents |
| --- | --- |
| `parsed_data.json` | Rule definitions, translations, and release links. A new release replaces the rules for the Minecraft versions it covers. |
| `versions.json` | Selected release, revision, date, and parse status for each project and Minecraft version. A revision change can trigger a scan even if the version label stays the same. |
| `scans.json` | Git release asset keys and Fabric dependency constraints. |

The generator records empty first scans. If a replacement yields no rules for a previously covered Minecraft version, the generator keeps the old rules and retries next time. It deletes temporary JARs after each project and caches public HTTP responses, validators, and enum constants in `build/metadata`.

The [update workflow](../.github/workflows/update_rules.yml) runs daily at 04:17 UTC or manually on `main`. Only changes to `parsed_data.json` trigger a [site deployment](../frontend/README.md#deployment-and-discord-notifications) from this workflow. The generator uses `GITHUB_TOKEN` when available and pauses requests to rate-limited hosts for the rest of the run.
