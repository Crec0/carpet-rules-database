# Carpet Rules generator

The Kotlin generator builds [the rule database](../data/parsed_data.json) from published Fabric JARs. It reads compiled classes and translations without executing mod code. For unpublished mods, it can also [parse Java source](#unpublished-java-projects).

To register an extension, start with the [catalog guide](../README.md#catalog). Use this guide to test a parser, check release coverage, or diagnose a missing rule.

## Test one project

Use JDK 26 and run the commands from `generator/`. On Windows, replace `bash gradlew` with `.\gradlew.bat`.

Validate [the catalog](../data/repos.toml) before downloading releases. A successful run prints the number of valid projects. Validation checks the catalog structure and values. It cannot confirm that a class or translation file exists in a release.

```sh
bash gradlew run --args="--validate"
```

To check both rule extraction and Minecraft compatibility, scan up to two new Carpet Extra releases in an isolated directory.

```sh
bash gradlew run --args="--project=gnembon/carpet-extra --limit=2 --output=build/preview/parsed_data.json"
```

Look for `accurateBlockPlacement` in `build/preview/parsed_data.json`. Check its type, default value, and `releases[].minecraft`. If a version is missing, inspect `build/preview/versions.json` for the selected release and parse status. The scanner may also fetch Fabric Carpet to resolve shared validators and enums.

**Use a fresh output directory when retesting the same release.** Online scans resume from [saved state](#release-selection-and-saved-state). Running `bash gradlew run` without arguments scans the entire catalog and updates the repository's `data/` files.

### Test a local JAR

If you already have the JARs, pass their paths after the project selector. Replace the example filenames with your builds.

```sh
bash gradlew run --args="--project=gnembon/carpet-extra old.jar new.jar"
```

Local scans require exactly one matching project. Each run writes a fresh `build/local.json` and keeps the input JARs. Use this mode to compare extracted definitions. Publication links, dates, and Minecraft version tags are available only from online scans.

After editing the generator, run `bash gradlew check` for ktlint and the test suite.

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

Use `parser = "rulefactory"` for mods that build rules with `RuleFactory.of` or `RuleFactory.create`. The parser still reads annotations. List each class that contains builder calls in `settings-files`. Carpet Igny Addition defines its rules in `com/liuyue/igny/IGNYSettings.class`.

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

If a class moved, keep the old path alongside the new one so the same entry covers earlier releases. Carpet Fixes uses both paths below.

```toml
settings-files = ["carpetfixes/CarpetFixesSettings", "carpetfixes/CFSettings"]
```

### Unpublished Java projects

Set `source-fallback = true` to scan the default branch when a publisher returns an empty release list. For Modrinth or CurseForge, also set `repository-host` so the scanner knows where to fetch source code. Anvil Crush publishes on Modrinth and hosts its code on GitLab.

```toml
[[carpet-extension]]
display-name = "Anvil Crush"
repository = "Ma_124/mc-anvil-crush"
jar-publisher = "modrinth"
project-id = "bz2FsRmv"
repository-host = "gitlab"
source-fallback = true
settings-files = ["technicalma/carpet/anvilcrush/AnvilCrushSettings"]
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

For a Git project, `--scan-limit` controls how many unseen JARs the scanner inspects to determine compatibility. `--limit` controls how many releases it parses for rules. Set `--scan-limit=0` to reuse recorded compatibility without inspecting new assets.

## Release selection and saved state

For each stable Minecraft version, the generator selects the newest compatible stable mod release. Modrinth and CurseForge supply version tags. For Git hosts, the scanner reads Fabric dependency constraints from the JARs. It never guesses compatibility from filenames.

Online scans keep three files together.

| File | Contents |
| --- | --- |
| `parsed_data.json` | Rule definitions, translations, and release links. A new release replaces the rules for the Minecraft versions it covers. |
| `versions.json` | Selected release, revision, date, and parse status for each project and Minecraft version. A revision change can trigger a scan even if the version label stays the same. |
| `scans.json` | Repository names, Git release asset keys, and Fabric dependency constraints. |

### Modrinth request batching

When a run includes multiple Modrinth projects, the generator checks up to 100 projects per request. It reuses release lists in `build/metadata/modrinth/` while the project ID, update timestamp, and version IDs match. GitHub Actions restores these lists between runs.

The generator fetches changed versions in batches of up to 100 IDs. Projects with more than 100 versions use their individual release endpoint for a refresh. Missing or incomplete bulk results also trigger individual requests.

The generator refreshes each list after seven days to catch edits that leave the project metadata unchanged. To check a project immediately, use `--project`. This bypasses the saved list and still uses the HTTP cache.

### Remove a project

Delete its entry from `repos.toml`. The next online run removes its records from `versions.json` and `scans.json`. Even with `--project`, the generator checks the entire catalog before it removes records. If you use `--config` with a smaller catalog, give it a separate output directory.

Older scan records contain only asset hashes. The generator matches them to repositories as it lists releases. It discards unmatched hashes after a successful full run. This cleanup leaves published rules in `parsed_data.json` intact.

An initial scan that finds no rules still counts as scanned. If a replacement yields no rules for a Minecraft version that already has data, the generator keeps the previous rules and retries on the next run.

The generator deletes temporary JARs after each project. It caches public HTTP responses, validators, and enum constants in `build/metadata`. It uses `GITHUB_TOKEN` when available and pauses requests to rate-limited hosts for the rest of the run.

## Diagnose a stalled scan

Find the last project in the log, then check its most recent request or processing step. A server can return HTTP 200 and still time out while the generator reads the response body. Check the final request outcome before treating a download as complete.

The timeout count covers HTTP attempts during the current run. A rate limit pauses requests to that host for the rest of the run. It does not count as a timeout.

## Scheduled updates

The [update workflow](../.github/workflows/update_rules.yml) runs daily at 04:17 UTC or manually on `main`. Only changes to `parsed_data.json` trigger a [site deployment](../frontend/README.md#deployment-and-discord-notifications) from this workflow.
