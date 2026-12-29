# Carpet Rules frontend

The SvelteKit build reads [parsed rules](../data/parsed_data.json), [project names](../data/repos.toml), and [manual rule options](#manual-rule-options). It writes the static site to `frontend/build/`. See [Run the frontend](../CONTRIBUTING.md#run-the-frontend) for setup and checks.

## Site settings

[`data/site.json`](../data/site.json) contains public settings. The build validates the file and generates `CNAME` and `site.webmanifest`. Changes take effect on the next build. Keep tokens and webhook URLs in GitHub Actions secrets.

| Setting | Purpose |
| --- | --- |
| `name` | Full site name in page titles, the About page, the web manifest, and Discord summaries. |
| `shortName` | Name in the header, rule previews, the app launcher, and the Discord sender name. |
| `domain` | Lowercase hostname without a scheme or path. Used for HTTPS links, preview images, GitHub Pages, and the Umami host check. |
| `repository` | GitHub `owner/repository` for project, commit, and issue links. Gradle also uses it in the generator's HTTP user agent. |
| `branch` | Branch for the catalog guide link. Deployment workflows still run on `main`. |
| `pageSize` and `pageSizes` | Default rules per page and the choices in the menu. The list must contain distinct positive integers and include the default. |
| `umami.enabled` | Set to `false` to disable analytics. The script URL and website ID can then be empty strings. |
| `umami.scriptUrl` | Full HTTPS URL of the Umami tracking script. |
| `umami.websiteId` | Public website ID from Umami. |

## Manual rule options

[`data/rule-options.toml`](../data/rule-options.toml) fills in missing choices on rule cards, in previews, and in statistics. The frontend keeps any choices the mod already supplies. Changes take effect at build time without a rescan.

For example, this entry lists the accepted permission levels for `String` rules in the `command` category. Other `String` rules keep their own options.

```toml
[[options]]
type = "String"
category = "command"
required = ["true", "false", "ops", "0", "1", "2", "3", "4"]
```

For a rule that accepts other values too, `suggested` lists examples. This hypothetical entry applies only to `exampleRule` in Carpet Extra.

```toml
[[options]]
type = "String"
name = "exampleRule"
whitelist = ["gnembon/carpet-extra"]
suggested = ["low", "medium", "high"]
```

| Field | Requirement |
| --- | --- |
| `type` | Required. Matches the type on the card exactly. |
| `required` or `suggested` | Exactly one is required. Each takes a nonempty list of distinct strings. Numbers and booleans also need quotes. |
| `name` | Optional. Matches the exact rule identifier. |
| `category` | Optional. Matches a whole category, ignoring case. |
| `whitelist` | Optional. Omitting it allows every project. An empty list allows none. |
| `blacklist` | Optional. Excludes a project even if the whitelist includes it. |

Both project lists accept exact `repository` or `display-name` values from the catalog. All conditions in an entry must match. Within a type, the frontend checks entries with both name and category first, then name alone, category alone, and finally type alone. The first entry wins a tie. The [frontend tests](../CONTRIBUTING.md#check-manual-rule-options) validate the file.

## Search and statistics

Search ranks rule names ahead of descriptions. [**Exact Name**](https://carpet-rules.crec.dev/?name=hopperCounters&strict=1) matches a full name or translation, ignoring case and spaces. Filters apply before the site groups rules by project display name and rule name. The card shows the newest matching definition.

[Statistics](https://carpet-rules.crec.dev/statistics/) counts each card once per supported Minecraft version. **Options by Type** counts distinct required and suggested values separately across all definitions. For example, if every boolean rule requires `true` or `false`, the table shows two required choices. **Rules Without Options** counts individual definitions.

### Search index

The initial English HTML includes the visible cards, release tables, and pagination links. Focusing search, filtering across rules, changing the page size, or switching languages loads `rules.json` once per page. If the request fails, the saved pages remain available.

## Deployment and Discord notifications

The [Pages workflow](../.github/workflows/pages.yml) runs on changes to site inputs on `main`, generator requests, and manual runs. If the inputs match the last successful deployment, it skips the build and notification. The [build action](../.github/actions/build-site/action.yml) caches Bun packages, fonts, and preview images.

The Actions summary reports the rule count and deployment result. It compares the current catalog with the last successful Pages run. Each changed project gets one line, such as `Carpet Extra => M: 12, A: 2, D: 0`. The counts cover modified, added, and deleted rules. Changes to several releases of one rule count as one modification.

Discord notifications are optional. The repository secret `CARPET_RULES_WEBHOOK_URL` enables them. `CARPET_RULES_AVATAR_URL` sets an optional avatar.

## Umami analytics

The [tracker](src/lib/analytics.ts) runs only on the configured domain and respects Do Not Track. It records pageviews, search result counts, filter selections, rule interactions, and index failures. It omits search text, query strings, and fragments. The `empty = true` property on `search/rules` identifies searches with no results.
