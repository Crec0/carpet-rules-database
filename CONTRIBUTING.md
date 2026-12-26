# Contribute to Carpet Rules

To add a mod, follow [Add your extension](README.md#catalog). For code changes, discuss your idea in a [GitHub issue](https://github.com/Crec0/carpet-rules-database/issues) or contact `crec0` on Discord before opening a pull request.

Fork the repository and clone your fork. For generator commands, use JDK 26 in `generator/`. On macOS and Linux, replace `.\gradlew.bat` with `bash gradlew`.

## Preview a scan

From `generator/`, use a separate output directory to keep the checked-in data intact. This example scans up to two new Carpet TIS Addition releases. It may also fetch Fabric Carpet to resolve validators and enum constants.

```powershell
.\gradlew.bat run --args="--project=jE0SjGuf --limit=2 --output=build/preview/parsed_data.json"
```

Inspect `build/preview/parsed_data.json`. Repeated runs resume from the [saved state](generator/README.md#release-selection-and-saved-state). To test parser changes on the same releases, choose a new, empty directory.

If you already have local JARs, replace `old.jar` and `new.jar` with their paths. This command writes `build/local.json` and leaves both JARs on disk.

```powershell
.\gradlew.bat run --args="--project=jE0SjGuf old.jar new.jar"
```

To update the repository's `data/` files for all projects, run `.\gradlew.bat run` from `generator/`.

## Check generator changes

From `generator/`, run `.\gradlew.bat check` for ktlint and the generator tests. To check formatting alone, run `.\gradlew.bat ktlintCheck`. To apply automatic fixes, run `.\gradlew.bat ktlintFormat`.

## Run the frontend

Use Bun and Node.js in `frontend/`. The [Pages build](.github/actions/build-site/action.yml) uses Node.js 24.

1. Install the locked dependencies with `bun install --frozen-lockfile`.
2. Start Vite with `bun run dev`.
3. Open the local URL that Vite prints.

## Check manual rule options

After installing the frontend dependencies, work from `frontend/`.

1. Add an entry to [`data/rule-options.toml`](data/rule-options.toml) using the [manual options examples](frontend/README.md#manual-rule-options).
2. Run `bun test tests/filters.test.mjs` to validate the file.
3. Check the affected cards and `/statistics/` on the local site. For command permissions, try `/?type=String&category=COMMAND`.

## Check frontend changes

Run the same checks as GitHub Pages after installing the frontend dependencies.

1. From the repository root, run `bun test ./.github/scripts/automation.test.mjs`. These tests simulate the Discord webhook.
2. In `frontend/`, run `bun run lint` for ESLint and Stylelint.
3. Run `bun run check` for Svelte and TypeScript diagnostics.
4. Run `bun test tests/filters.test.mjs`.

## Check load performance

Use a production build because the development server includes debugging code and source maps.

1. In `frontend/`, run `bun run build`.
2. Start the local preview with `bun run preview`.
3. Open the preview URL in a clean browser profile.
4. Check the network requests against the [search index behavior](frontend/README.md#search-index).
5. Disable JavaScript and reload the page. Check that the release tables and pagination links still work.

## Submit a change

Push your branch to your fork. Open a pull request against `main` and describe the change and the checks you ran.
