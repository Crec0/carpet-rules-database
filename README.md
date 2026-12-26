# Carpet Rules database

[Search Carpet Rules](https://carpet-rules.crec.dev/) to find rules from Fabric Carpet and its extensions. Choose a Minecraft version to see each rule's description, default value, and available options. The database tracks the newest compatible stable mod release for each Minecraft version.

<a name="catalog"></a>

## Add your extension

Check the [catalog](data/repos.toml) and [existing requests](https://github.com/Crec0/carpet-rules-database/issues?q=is%3Aissue) for your mod first.

To request an addition, [open the mod request form](https://github.com/Crec0/carpet-rules-database/issues/new?template=add-mod.yml). Include the public source repository and release page. If you have no published JAR, enter `Source only`.

For a pull request, add one `[[carpet-extension]]` entry to [`data/repos.toml`](data/repos.toml). Choose the example for your publisher and replace the values with your own.

We recommend `settings-files` for every extension. The generator finds classes ending in `Settings` automatically. For other class names, you must include the path or the scanner skips those rules.

If your mod ships translations, we also recommend `lang-file-path`. It gives your mod's language directory priority when several files define the same key.

### Add a Modrinth or CurseForge project

Prefer Modrinth if you publish on both sites. The first four fields are required.

```toml
[[carpet-extension]]
display-name = "Carpet Extra"
repository = "gnembon/carpet-extra"
jar-publisher = "modrinth"
project-id = "VX3TgwQh"
settings-files = ["carpetextra/CarpetExtraSettings"] # Recommended
lang-file-path = "carpet-extra/lang/en_us.json" # Recommended for translations
```

Modrinth accepts a project ID or slug. For CurseForge, set `jar-publisher = "curseforge"` and enter the numeric `project-id` in quotes.

### Add a GitHub, GitLab, or Codeberg project

The first three fields are required. Use `github`, `gitlab`, or `codeberg` for `jar-publisher`. The generator looks for releases in `repository`.

```toml
[[carpet-extension]]
display-name = "Carpet Addons"
repository = "whoImT/carpet-addons"
jar-publisher = "github"
settings-files = ["carpetaddons/CarpetAddonsSettings"] # Recommended
lang-file-path = "carpetaddons/lang/en_us.json" # Recommended for translations
```

If you have no published JAR, add `source-fallback = true` to the entry. The generator can then read [annotated Java rules](generator/README.md#unpublished-java-projects) from the default branch.

### Extension settings

An entry can pass validation even if the scanner misses rules or translations. Use the settings that match your mod.

| Field | When to include it | Value |
| --- | --- | --- |
| `display-name` | Required | The project name shown on the site. |
| `repository` | Required | The unique source path, such as `"gnembon/carpet-extra"`. GitLab also accepts `"group/subgroup/repository"`. |
| `jar-publisher` | Required | `"modrinth"`, `"curseforge"`, `"github"`, `"gitlab"`, or `"codeberg"`. |
| `project-id` | Required for Modrinth and CurseForge | A Modrinth ID or slug, or a quoted positive CurseForge project number. For Git releases, set this only if the release repository differs from `repository`. |
| `settings-files` | Recommended for all extensions | For `src/main/java/example/Rules.java`, use `["example/Rules"]`. Include old and new paths for renamed classes. For RuleFactory, list every class that defines rules. |
| `lang-file-path` | Recommended for mods with translations | One English file relative to `assets/`. The scanner detects standard `en_us` files. Specify the path for other filenames. Supported extensions are `.json`, `.json5`, `.yaml`, and `.yml`. |
| `repository-host` | For Modrinth or CurseForge when the source is on GitLab or Codeberg, or when scanning source | Links default to GitHub. Source scans require `"github"`, `"gitlab"`, or `"codeberg"` explicitly. Git releases already identify the host. |
| `source-fallback` | Required to scan unpublished Java rules | Set to `true` to check the default branch when the publisher lists no releases and the database has no published rules. Defaults to `false`. |
| `parser` | Required for RuleFactory builders | Use `"rulefactory"` for `RuleFactory.of` or `RuleFactory.create` in JARs. The default `"annotations"` skips builders. |
| `rule-annotation-overrides` | For custom annotations the scanner misses | Use `["Setting"]` for `@Setting`. The scanner checks these names before `@Rule` and other annotations ending in `Rule`. |
| `rules-root` | For translation keys the scanner misses | For `example.settings.fastCrafting.desc`, use `"example.settings"`. The scanner already recognizes `carpet.rule` and `rule`. |

See the [generator examples](generator/README.md#optional-settings) for RuleFactory, renamed classes, and separate source hosts.

### Add options for custom types

If a custom rule type defines its choices only at runtime, add them to [`data/rule-options.toml`](data/rule-options.toml). The scanner reads your mod without running it, so it cannot discover those choices.

Match the `type` shown on the rule card. Use `required` for the complete list of accepted values or `suggested` for examples. If the choices apply only to your extension, include its `repository` in `whitelist`. See the [manual rule options examples](frontend/README.md#manual-rule-options).

### Check your entry

From `generator/` with JDK 26, run `bash gradlew run --args="--validate"` on macOS or Linux. On Windows, run `.\gradlew.bat run --args="--validate"`.

Validation checks the catalog without downloading mods. [Preview the scan locally](CONTRIBUTING.md#preview-a-scan) to check for missing rules and translations. When your entry is ready, open a pull request against `main`.

## Report a problem

[Report a missing rule, incorrect value, or website issue](https://github.com/Crec0/carpet-rules-database/issues/new?template=report-issue.yml). Include the affected mod and Minecraft versions. For code changes, see [Contributing](CONTRIBUTING.md). To host a copy, check the [site settings](frontend/README.md#site-settings) before deploying.
