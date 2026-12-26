# Carpet Rules database

A searchable database of rules from Fabric Carpet and its extensions. The generator reads published jars and can scan Java source for unpublished projects.

Rules with the same name and project display name share one card. It shows the definition for the newest matching Minecraft version. **View Other Variants** opens the remaining matches. Selecting a version filters out incompatible variants.

Open **Statistics** next to the results count to explore projects, Minecraft versions and duplicate names. In **Options by Type**, click a row to inspect distinct required and suggested choices. Click a type name to browse matching rules or a count under **Rules Without Options** to see which definitions need attention.

[Catalog](#catalog) · [Manual rule options](#manual-rule-options) · [Contribute](#contribute)

## Sharing rules

Use **Copy Link** on a rule card and paste the link into chat. Each card has its own `/rule/<id>/` page, even when two projects use the same rule name. The link retains selected Minecraft versions. Older `?rule=<id>` links still open in the browser.

The frontend build generates Open Graph metadata and a 1200 × 630 PNG for each card. Chat previews use the English card and its full Minecraft compatibility range. Open the link for the selected versions, local translations and individual release links. The chat app controls how much of the preview it displays.

## Contribute

The [About page](https://carpet-rules.crec.dev/about/) explains how to request a mod or report a problem. Search [existing issues](https://github.com/Crec0/carpet-rules-database/issues?q=is%3Aissue) first.

### Adding your project

Use the [add a mod form](https://github.com/Crec0/carpet-rules-database/issues/new?template=add-mod.yml) with the repository and release URLs. Enter `Source only` if there are no published jars.

To submit a pull request, add your extension to [data/repos.toml](data/repos.toml). The [catalog](#catalog) covers supported publishers, source hosts, settings files and translations. If a rule has no choices in the published data, see [manual rule options](#manual-rule-options).

### Reporting an issue

Use the [general issue form](https://github.com/Crec0/carpet-rules-database/issues/new?template=report-issue.yml) for missing rules, incorrect data or website problems. Include the affected versions and use **Copy Link** on the relevant rule card when possible.

### Code contributions

Please make an issue or contact me over on [discord](#contact) to discuss your ideas before submitting a pull request.
Once you are good to go, follow the steps below to submit a pull request.

- Fork/Clone the repo
- Change your directory to the local copy

#### Working on Frontend

- Run `cd frontend`
- Run `bun i` to install required dependencies
- Run `bun run dev` to start vite server
- Add your modifications to the repo
- Run `bun run lint`, `bun run check` and `bun test tests/filters.test.mjs`
- Push
- Open a PR :)

#### Working on generator

- Open `generator` with JDK 26.
- Run `bash gradlew check` for ktlint and the tests. Validate the catalog with `bash gradlew run --args="--validate"`. Use `gradlew.bat` on Windows.
- See the [generator guide](generator/README.md) for local and incremental scans.

Once you are finished, push the changes and make a PR

### Contact

Find me on Discord as `crec0`.

## Catalog

Use [`data/repos.toml`](data/repos.toml) or pass `--config=path.toml`. From `generator/`, run `bash gradlew run --args="--validate"` on Unix or `.\gradlew.bat run --args="--validate"` on Windows to check the entire catalog without network requests. Validation runs before every scan. Errors identify the source file and table number or TOML syntax position.

Declare Fabric Carpet once in `[carpet]` and each extension in its own `[[carpet-extension]]` table. Every project must specify `jar-publisher`. The generator scans Carpet first regardless of table order and automatically shares its validator descriptions with extensions for matching Minecraft versions. Custom catalogs can contain just the base mod or just extensions.

```toml
[carpet]
display-name = "Carpet"
repository = "gnembon/fabric-carpet"
jar-publisher = "modrinth"
project-id = "TQTTVgYE"
settings-files = ["carpet/CarpetSettings"]

[[carpet-extension]]
display-name = "Carpet Addons"
repository = "whoImT/carpet-addons"
jar-publisher = "github"
settings-files = ["carpetaddons/CarpetAddonsSettings"]
lang-file-path = "carpetaddons/lang/en_us.json"
```

| Key | Accepted value |
| --- | --- |
| `display-name` | Required nonblank display name. |
| `repository` | Required unique source repository in `owner/repository` form. GitLab also accepts subgroups such as `group/subgroup/repository`. Used for repository links and grouping. |
| `jar-publisher` | Required publication provider. Use `modrinth`, `github`, `gitlab`, `codeberg` or `curseforge`. |
| `project-id` | Required Modrinth ID or slug, or positive CurseForge numeric ID as a quoted string. Git hosts default to `repository` and accept an explicit repository path. |
| `repository-host` | Git host for a Modrinth or CurseForge project. Accepts `github`, `gitlab` or `codeberg`. The site assumes GitHub links when omitted for these two providers. Git release sources already identify the host. |
| `source-fallback` | Optional boolean, default `false`. Enable Java source scanning when there is no published release jar. Requires a Git release source or an explicit `repository-host`. |
| `parser` | `annotations` (default) or `rulefactory`. The latter also reads static `RuleFactory.of` and `RuleFactory.create` builder chains. |
| `settings-files` | Optional array of case-sensitive slash-separated class paths without a leading slash or source/class extension. Keep alternate names for renamed or moved classes. |
| `rule-annotation-overrides` | Optional array of simple annotation names. Explicit names take priority over automatic Rule detection. |
| `lang-file-path` | Relative English language path under assets, ending in `.json`, `.json5`, `.yaml` or `.yml`. The scanner also detects en_us files in jars with different layouts. |
| `rules-root` | Dotted translation prefix such as `carpet.rule`. Omit it for automatic lookup. |

Unknown keys, duplicate repositories or publication IDs, wrong types, untrimmed strings, invalid paths and empty or repeated list entries are rejected. Source branches and the legacy parser-specific table headers are no longer used.

### Changes between versions

Each jar and nested Fabric module is scanned separately. Keep all known class paths for a project in `settings-files`. The scanner also detects classes ending in Settings. For RuleFactory projects, configured class names limit which builders are scanned. For example, one extension can declare both its current and historical names.

```toml
settings-files = ["example/Settings", "legacy/OldRules"]
```

### Rule languages

Keep `lang-file-path` as one English path. The scanner reads matching language files from the mod, including translations alongside the English file. It accepts JSON, JSON5 and YAML. The language selector in the header changes the interface and rule text together. The site uses the closest available browser language on the first visit and remembers manual selections. Missing translations fall back to `en_US`. Rule commands and category filters keep their original identifiers.

The optional `translations` array on a rule groups identical translations by language and compatible Minecraft versions. Each entry can supply a translated name, description, extras or validator text. Identical English rules keep the same shared link when translations change. Source-only translations apply to the source revision.

### Unpublished Java projects

Enable fallback on individual projects. Both examples below use the same parser. The second checks Modrinth for jars and links to Codeberg for source.

```toml
[[carpet-extension]]
display-name = "Example"
repository = "team/example"
jar-publisher = "gitlab"
source-fallback = true
settings-files = ["example/Settings"]

[[carpet-extension]]
display-name = "Stackable Shulkers Fix"
repository = "kikugie/stackable-shulkers-fix"
jar-publisher = "modrinth"
project-id = "qr7VQIiR"
repository-host = "codeberg"
source-fallback = true
settings-files = ["dev/kikugie/shulkerfix/carpet/ShulkerFixSettings"]
```

The generator checks the default branch only after a successful release lookup finds no suitable jar. See the [source scanning guide](generator/README.md#unpublished-java-projects) for compatibility checks and parser limitations.

## Manual rule options

Edit [data/rule-options.toml](data/rule-options.toml) to supply options for rule definitions whose parsed options are empty or missing. The website applies these entries to cards, shared previews and statistics at build time. No rescan is needed. The parsed JSON, scan history and share IDs stay unchanged.

### Command permissions

The two existing entries below cover permission rules declared in different ways. Every `CommandPermissionLevel` rule qualifies by type. A `String` rule must also have the `command` category, even if its name starts with `command`.

```toml
[[options]]
type = "CommandPermissionLevel"
required = ["true", "false", "ops", "0", "1", "2", "3", "4"]

[[options]]
type = "String"
category = "command"
required = ["true", "false", "ops", "0", "1", "2", "3", "4"]
```

For example, a String rule tagged **FEATURE** and **COMMAND** qualifies. A String rule tagged only **FEATURE** does not. If a release already specifies just `true`, `false` and `ops`, the website preserves those three choices for that release.

### A project-specific exception

This example suggests three choices for a hypothetical `exampleRule`. The blacklist excludes Carpet Extra, leaving only Fabric Carpet eligible for this entry. Other projects can still match the broader fallback above.

```toml
[[options]]
type = "String"
category = "command"
name = "exampleRule"
suggested = ["true", "false", "ops"]
whitelist = ["gnembon/fabric-carpet", "gnembon/carpet-extra"]
blacklist = ["gnembon/carpet-extra"]
```

### Matching and validation

- Match the exact `type` on the card. Optional `category` matches one whole category, ignoring case. Optional `name` matches an exact rule identifier. Both conditions must match when both are present.
- Within a type, the website checks eligible entries in this order — name and category together, name alone, category alone, then type alone. The first entry wins ties.
- Use `required` for a fixed set of accepted values or `suggested` for recommendations. Choose exactly one and supply a nonempty list of distinct strings. Quote numbers and booleans.
- Each project list accepts exact `repository` or `display-name` values from [data/repos.toml](data/repos.toml). An omitted whitelist allows all projects. An empty whitelist allows none. The blacklist excludes matches even when they are whitelisted.
- Run `bun test tests/filters.test.mjs` from `frontend/` to validate the configuration. Unknown projects, misspelled fields and invalid lists fail validation. Use `bun run dev` to check `/?type=String&category=COMMAND` and `/statistics/` locally.
