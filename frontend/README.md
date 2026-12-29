# Carpet Rules frontend

The SvelteKit frontend builds a static, searchable site from the [checked-in rule database](../data/parsed_data.json). You can work on the UI, search, or statistics without running the generator or contacting mod publishers.

## Run locally

Use Bun and Node.js 24 to match the Pages build. From `frontend/`, run the following commands.

```sh
bun install --frozen-lockfile
bun run dev
```

Open the URL Vite prints. To test search and filtering together, append `/?type=String&category=COMMAND`. Each result should be a `String` rule with the `COMMAND` category.

### Build and verify the static site

```sh
bun run lint
bun run check
bun test tests/filters.test.mjs
bun run build
bun run preview
```

The build writes the site to `frontend/build/`. Use the preview server to [check search loading and pagination](../CONTRIBUTING.md#check-load-performance) under production conditions.

## Choose the right input

The [catalog loader](src/lib/server/catalog.ts) combines project metadata with rule definitions before it builds cards and the search index.

| Change | Where to make it |
| --- | --- |
| Project name, source host, or publisher | [`data/repos.toml`](../data/repos.toml) |
| Missing rule, incorrect default, or release coverage | Check the [generator output and saved state](../generator/README.md#release-selection-and-saved-state). The next scan can overwrite manual edits to `parsed_data.json`. |
| Missing choices or incorrect defaults | [`data/rule-options.toml`](../data/rule-options.toml) |
| Site name, domain, pagination, or analytics | [`data/site.json`](../data/site.json) |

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

To override a default without changing the rule's options, use a separate entry. This example sets the displayed default for every version of `exampleRule` in Carpet Extra.

```toml
[[options]]
type = "String"
name = "exampleRule"
whitelist = ["gnembon/carpet-extra"]
default = "medium"
```

| Field | Requirement |
| --- | --- |
| `type` | Required. Matches the type on the card exactly. |
| `default` | Optional string. Overrides even a known default. Quote numbers and booleans, such as `"0"` or `"false"`. |
| `required` or `suggested` | Choose one unless you only set `default`. Each takes a nonempty list of distinct strings. Numbers and booleans also need quotes. |
| `name` | Optional. Matches the exact rule identifier. |
| `category` | Optional. Matches a whole category, ignoring case. |
| `whitelist` | Optional. Omitting it allows every project. An empty list allows none. |
| `blacklist` | Optional. Excludes a project even if the whitelist includes it. |

Use exact `repository` or `display-name` values from the catalog in project lists. An unknown project fails validation.

### Which entry wins?

The frontend matches defaults and choices independently. A default can override a parsed value. Choices only fill gaps. After checking the type and project lists, the frontend uses this priority for each field.

1. Rule name and category
2. Rule name only
3. Category only
4. Type only

The first entry in the file wins a tie. For example, if `exampleRule` belongs to `command` in Carpet Extra, the name match above supplies the three suggestions instead of the category's permission levels.

Run `bun test tests/filters.test.mjs` after editing the file. Check the affected card and `/statistics/`. Manual choices appear in the frontend only, so the generated JSON stays unchanged.

## Search and statistics

Search ranks name matches ahead of description matches. [Exact Name](https://carpet-rules.crec.dev/?name=hopperCounters&strict=1) matches a full rule name or its translation, ignoring case and spaces.

The site filters individual rule definitions before grouping them by project display name and rule name. Each group becomes one card. Selecting an older Minecraft version can therefore change the default or options on a card.

The [statistics page](https://carpet-rules.crec.dev/statistics/) uses different units for each breakdown.

| Breakdown | What counts once |
| --- | --- |
| Minecraft version | A card that supports that version, even if several definitions match. |
| Options by Type | A distinct choice for that type across all definitions. Required and suggested choices count separately. |
| Rules Without Options | A definition with no choices after applying manual options. Excludes Java primitives and `String`. |

For example, a hundred boolean rules that all require `true` or `false` contribute two required choices to the `boolean` row.

### Search index

The initial English HTML includes cards, release tables, and pagination links. Focusing search, applying filters, changing the page size, or switching languages loads `/rules.json?v=<revision>`. The browser reuses the index for subsequent searches on that page.

If the search warning appears, check the `rules.json` request in the network panel. The prerendered pages remain usable while the index is unavailable.

## Site settings

[`data/site.json`](../data/site.json) contains public settings. When hosting a fork, update `domain` and `repository`. Set `umami.enabled` to `false` unless you supply your own tracking configuration. The build validates the file and generates `CNAME` and `site.webmanifest`. Changes take effect on the next build. Keep tokens and webhook URLs in GitHub Actions secrets.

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

## Deployment and Discord notifications

The [Pages workflow](../.github/workflows/pages.yml) runs on changes to site inputs on `main`, generator requests, and manual runs. If the inputs match the last successful deployment, it skips the build and notification. The [build action](../.github/actions/build-site/action.yml) caches Bun packages, fonts, and preview images.

The Actions summary reports the rule count and deployment result. It compares the current catalog with the last successful Pages run. Each changed project gets one line, such as `Carpet Extra => M: 12, A: 2, D: 0`. The counts cover modified, added, and deleted rules. Changes to several releases of one rule count as one modification.

Discord notifications are optional. The repository secret `CARPET_RULES_WEBHOOK_URL` enables them. `CARPET_RULES_AVATAR_URL` sets an optional avatar.

## Umami analytics

The [tracker](src/lib/analytics.ts) runs only on the configured domain and respects Do Not Track. It records pageviews, search result counts, filter selections, rule interactions, and index failures. It omits search text, query strings, and fragments. The `empty = true` property on `search/rules` identifies searches with no results.
