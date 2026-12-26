# Carpet Rules frontend

Run these commands from `frontend/` with Bun and Node.js installed.

```sh
bun install --frozen-lockfile
bun run lint
bun run check
bun test tests/filters.test.mjs
bun run dev
```

`bun run lint:js` runs ESLint on the TypeScript, Svelte components, tests and GitHub Actions scripts. `bun run lint:css` runs Stylelint on CSS files and component styles. The Pages build runs both with `bun run lint`.

The SvelteKit app reads [the parsed rules](../data/parsed_data.json), [project settings](../data/repos.toml) and [manual options](../data/rule-options.toml) at build time. Run `bun run build` to generate the static site in `build/`, including paginated listings, individual rule pages and link preview images.

See the [catalog](../README.md#catalog) and [manual rule options](../README.md#manual-rule-options) for configuration examples and validation steps.

## Searching and filtering

Search uses fuzzy matching by default. Select the **Exact Name** icon in the search bar to match a full rule name or its translation, ignoring case and spaces. For example, `/?name=hopperCounters&strict=1` skips partial names and description matches. Duplicate links on the statistics page enable this mode automatically.

The searchable **Type** list supports multiple selections, such as `/?type=int&type=double`. Each list reflects the other filters. Filtering happens before folding, so a type that only appears in an older definition can still be found.

## Statistics

The [statistics page](src/routes/statistics/+page.svelte) counts one rule per project display name and rule name. Project and Minecraft version charts link to filtered results. Duplicate names across projects are listed separately from rules with multiple definitions in the same project.

The options table counts distinct values per type across all variants, including manual options. The required and suggested columns count independently. For example, boolean choices count as two even if many rules offer them. The last column counts definitions with empty or missing option lists. Use the dropdown to show only types with entries in a given column. Totals cover the visible rows. Click a row or focus its chevron and press Enter or Space to see required and suggested choices together. Select a type name to browse its rules or a missing count to list the exact definitions without options.

For float and double rules, the website shortens widened Java floats to the shortest label that rounds back to the same 32-bit value. For example, `0.05000000074505806` appears as `0.05`. The statistics table also treats equivalent numeric spellings such as `1` and `1.0` as one choice for these types. String choices remain literal. The original parsed values still determine the share IDs.

## Deployment and Discord notifications

The [Pages workflow](../.github/workflows/pages.yml) runs for site inputs pushed to `main`, generator dispatches and manual runs. It compares those inputs with the last successful Pages run before installing dependencies. Unchanged inputs skip the build, deployment and notification. A failed deployment can be retried by dispatching Pages again.

The [build action](../.github/actions/build-site/action.yml) caches Bun packages, CJK fonts and preview images. Each image is keyed by its rendered content. Changes to the renderer, logo or locked dependencies start a new image cache.

Set the repository secret `CARPET_RULES_WEBHOOK_URL` to enable Discord notifications. The optional `CARPET_RULES_AVATAR_URL` sets the webhook avatar. The Actions summary works without a webhook. Notifications report the total number of folded rules and the Pages result. An update or build failure before deployment is reported separately.

The summary compares the catalog with the previous commit (the first parent for merges). It lists added, updated and removed rules, new mod releases, Minecraft versions that appeared or disappeared, and changes in project support for existing versions. Each rule counts once per project, including when only its releases changed. Each list shows up to three examples and the remaining count. If the previous catalog is unavailable or incompatible, the summary says so.

Run `bun test ./.github/scripts/automation.test.mjs` from the repository root after installing frontend dependencies. The tests use a simulated webhook.

## About page and footer

The [About page](src/routes/about/+page.svelte) links to the [mod request and general issue forms](../.github/ISSUE_TEMPLATE/). Keep the template filenames in sync with the GitHub links.

The build reads the current Git commit and follows the history of `data/parsed_data.json`. The footer date advances when a new repository and rule name pair appears. Edits to an existing rule or additional releases alone leave the date unchanged. The footer omits metadata that cannot be determined from a shallow clone or source archive.

## Checking load performance

Run `bun run preview` after building and test the preview URL in a clean browser profile. The development server includes debugging code and source maps.

An English listing or shared link should work without fetching `rules.json`. Focusing search, filtering across rules, changing the page size or using another language loads the index once for the current page. Opening a release table needs no additional data. With JavaScript disabled, the saved pages include the release tables and pagination links.

## Umami analytics

The [tracker configuration](src/lib/analytics.ts) uses the existing Umami website ID on `carpet-rules.crec.dev`. Local builds and browsers with Do Not Track enabled skip the script. Each full page load sends one pageview. Changing a filter or typing in the search bar does not create extra pageviews.

| Event | What it measures |
| --- | --- |
| `search/rules` | Result count and whether the result was empty after a 750 ms pause, including searches opened by URL |
| `filter/project`, `filter/category`, `filter/minecraft`, `filter/type` | Which values visitors select |
| `rule/releases`, `rule/source` | Which rules visitors inspect in detail |
| `link/publication`, `link/source` | Which providers, projects and rules visitors follow |
| `rule/copy`, `rule/shared` | Successful link copies and shared links that resolve to a single rule |
| `browse/page` | Page chosen, page size and whether filters were active |
| `catalog/load-error` | Failed attempts to load the search index |

To measure searches with no results, filter `search/rules` by `empty = true`. The frontend sends the page path and referring origin without search text, query strings or fragments.
