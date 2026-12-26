# Carpet rules generator

The generator reads published Fabric jars and can read Java source for unpublished projects. It never loads mod classes or executes project builds. Run it from this directory with JDK 26. On Unix use `bash gradlew` in place of `.\gradlew.bat`.

```powershell
.\gradlew.bat run --args="--validate"
.\gradlew.bat check
.\gradlew.bat run
.\gradlew.bat run --args="--project=jE0SjGuf --limit=2"
.\gradlew.bat run --args="--project=jE0SjGuf old.jar new.jar"
```

`check` runs ktlint and the generator tests. Use `.\gradlew.bat ktlintFormat` to apply automatic formatting and `.\gradlew.bat ktlintCheck` to check Kotlin files without running the tests.

The default online run updates `../data/parsed_data.json`. To preview a scan separately, specify `--output=build/preview/parsed_data.json`. Local jars require one selected project, stay on disk, and write to `build/local.json` by default. Local results have no known publication URL or published Minecraft targets.

See the [catalog](../README.md#catalog) for project settings, validation and language files. The website applies [manual rule options](../README.md#manual-rule-options) separately at build time.

## Unpublished Java projects

Enable [source fallback](../README.md#unpublished-java-projects) for projects that have no published jar.

After a successful empty release listing the generator checks the default branch's latest commit. It downloads a temporary ZIP pinned to that commit only for a new revision or missing data. API failures and jar parsing failures never trigger fallback. Existing published rules take priority. The first successfully parsed release replaces the project's source results.

The text parser uses the JDK Java syntax tree for annotated fields under `src/main/java`. It reads constants, enum options, simple validator returns, and English translations under `src/main/resources`. It ignores comments and test sources. Dynamic expressions may remain unresolved. RuleFactory builders still require a jar. The scanner rejects ambiguous archives with multiple rule-bearing modules and limits downloads to 64 MiB and Java inputs to 32 MiB.

Source rows have an empty `releases` list and a separate `source` object containing `revision`, `url` and `minecraft`. The version filter uses only stable Minecraft versions matched by the module's `fabric.mod.json` dependency, with simple placeholders resolved from `gradle.properties`. Unresolved compatibility leaves the list empty. The site labels these rules as unpublished.

## Release selection and saved state

For each Minecraft release the newest compatible stable publication wins. Modrinth and CurseForge supply game tags. GitHub, GitLab and Codeberg require inspecting Fabric dependency predicates, including ranges and wildcards. The scan index preserves these predicates. Unrestricted dependencies can match every stable Minecraft version. Missing compatibility is never inferred from a filename.

Each rule groups identical metadata and links to publication pages. The `published` field preserves the provider’s ISO 8601 timestamp. The releases table shows relative times. Hover over a time or tap it to see the exact date, time and system time zone. Prerendered pages show a calendar date until JavaScript runs. Local jars and source-only rules have no publication time. For example, a release entry looks like this.

```json
{
  "minecraft": ["26.4", "26.4.1"],
  "url": "https://modrinth.com/mod/TQTTVgYE/version/3vL3AIxh",
  "version": "26.4.1",
  "published": "2026-12-19T17:10:53.188744Z"
}
```

- `parsed_data.json` is the frontend database. New results replace only their covered game versions. A run that produces identical data leaves the file untouched.
- `versions.json` records the selected release, provider ID, revision, date and parse status per project and Minecraft version. A revision change can trigger a scan even if the version label is unchanged. Empty first scans are remembered. If a replacement has no rules for a previously covered game, the run fails, preserves the old rules and retries that release next time.
- `scans.json` stores opaque asset keys and Fabric dependency predicates for Git hosts. Keep all three files together between runs.

Online runs resume the output automatically. `--resume=path` selects a different starting database. `--report=path` and `--scans=path` override the state files beside the output. `--limit=N` allows N new parses per project (default 5). `--scan-limit=N` separately bounds compatibility discovery for Git hosts and defaults to the same limit. Zero uses only known compatibility records. Git hosts are checked newest first. Each run also works through older unscanned assets within this budget, including files added to historical releases.

Downloaded jars are temporary and removed after each project, including on parsing failure. The scanner caches HTTP metadata, base mod validator text and enum constants under `build/metadata`. To force a fresh parse after parser changes use a separate empty output directory. Missing base libraries are rebuilt on demand when parsing an extension, including single-project scans.

### Types, defaults and options

The scanner reads static assignments and compile-time constants without running mod code. Unassigned primitive fields use Java defaults of `false`, `0`, `0.0` or the null character (shown as `\u0000`). Unassigned boxed fields and unresolved expressions stay unknown. The scanner normalizes boxed types after reading the default so equivalent primitive and boxed rules can share a card.

Enum constants appear in declaration order as lowercase required options, including on lenient rules. A mod can use an enum from Carpet itself. The scanner checks the matching base mod releases and uses their constants only when the supported versions agree.

The database stores the enum's simple name. For example, `OldSettings$Mode` and `NewSettings$Mode` both become `Mode`. Releases share a stored definition when the rest of the rule metadata also matches. The website folds definitions with the same project display name and rule name into one card. Restoring an existing database applies the same type normalization without downloading jars again.

## Automation

The [update workflow](../.github/workflows/update_rules.yml) runs daily at 04:17 UTC or by manual dispatch on `main`. It tests and validates the catalog, restores Gradle caches and reuses public HTTP responses and validator libraries. An unchanged scan creates no commit or notification. Changes confined to `scans.json` and `versions.json` are committed without deploying the website.

When `parsed_data.json` changes, the workflow pushes the data and dispatches [Pages](../.github/workflows/pages.yml). Actions needs permission to push to `main` and dispatch workflows. See [deployment and Discord notifications](../frontend/README.md#deployment-and-discord-notifications) for setup.

Set `GITHUB_TOKEN` locally for authenticated GitHub API calls. Requests are sequential, spaced at least 1.1 seconds apart. The client backs off on server failures and pauses rate-limited hosts for the rest of the run.
