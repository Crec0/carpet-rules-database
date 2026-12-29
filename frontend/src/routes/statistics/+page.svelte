<script lang="ts">
    import { SvelteURLSearchParams } from "svelte/reactivity";
    import ArrowLeft from "lucide-svelte/icons/arrow-left";
    import ArrowUpRight from "lucide-svelte/icons/arrow-up-right";
    import ChevronDown from "lucide-svelte/icons/chevron-down";
    import { displayValue } from "#lib/catalog.js";
    import InfoPage from "../(components)/InfoPage.svelte";
    import { rulePath } from "#lib/share.js";
    import type { PageData } from "./$types";

    let { data }: { data: PageData } = $props();
    let project = $state("");
    let version = $state("");
    let type = $state("");
    const optionColumns = ["required", "suggested"] as const;
    type OptionColumn = (typeof optionColumns)[number];
    let expanded = $state<string>();
    let optionKind = $state<"" | OptionColumn | "missing">("");
    const rows = $derived.by(() => {
        const key = optionKind;
        if (!key) {
            return data.types;
        }
        const count = (row: PageData["types"][number]) => (key === "missing" ? row.missing : row[key].length);
        const matching = data.types.filter((row) => count(row) > 0);
        return matching.sort((a, b) => count(b) - count(a));
    });
    const totals = $derived.by(() => {
        const sum = { required: 0, suggested: 0, missing: 0 };
        for (const row of rows) {
            sum.required += row.required.length;
            sum.suggested += row.suggested.length;
            sum.missing += row.missing;
        }
        return sum;
    });

    let showFolded = $state(false);
    const games = $derived(data.projects.find((row) => row.name === project)?.games ?? data.games);
    const byVersion = $derived.by(() => {
        const bars = [];
        for (const game of data.versions) {
            const count = games[game];
            if (!count) {
                continue;
            }
            const href = browse({ minecraft: game, project });
            bars.push({ label: game, count, href });
        }
        return bars;
    });
    const byProject = $derived.by(() => {
        const bars = [];
        for (const row of data.projects) {
            const count = version ? row.games[version] : row.count;
            if (!count) {
                continue;
            }
            const href = browse({ project: row.name, minecraft: version });
            bars.push({ label: row.name, count, href });
        }
        return bars.sort((a, b) => b.count - a.count);
    });
    const missing = $derived(data.missing.filter((item) => !type || item.type === type));

    function browse(filters: Record<string, string>) {
        const params = new SvelteURLSearchParams();
        for (const [key, value] of Object.entries(filters)) {
            if (value) {
                params.set(key, value);
            }
        }
        return "/?" + params;
    }
</script>

<InfoPage page="statistics" languages={data.languages}>
    {#snippet children(ui)}
        {const m = $derived(ui.m)}
        {#snippet metric(label: string, count: number)}
            <div>
                <dt>{label}</dt>
                <dd>{ui.number(count)}</dd>
            </div>
        {/snippet}

        {#snippet columnHeading(label: string, shortLabel: string)}
            <th scope="col" aria-label={label} title={label}>
                <span class="full-label">{label}</span>
                <span class="short-label">{shortLabel}</span>
            </th>
        {/snippet}

        {#snippet bars(rows: { label: string; count: number; href: string }[])}
            {const max = $derived(Math.max(1, ...rows.map((row) => row.count)))}
            <div class="scroll bars">
                {#each rows as row (row.label)}
                    <a href={row.href} data-sveltekit-reload>
                        <span>{row.label}</span><strong>{ui.number(row.count)}</strong>
                        <i aria-hidden="true" style:width={(100 * row.count) / max + "%"}></i>
                    </a>
                {/each}
            </div>
        {/snippet}

        <main class="frame">
            <a class="back" href="/" data-sveltekit-reload><ArrowLeft size={16} />{m.browseRules}</a>
            <h1>{m.statistics}</h1>
            <p>{m.statsHelp}</p>
            <dl class="summary">
                {@render metric(m.rules, data.total)}
                {@render metric(m.projectsTotal, data.projects.length)}
                {@render metric(m.definitions, data.definitions)}
                {@render metric(m.duplicates, data.duplicates.length)}
            </dl>
            <nav aria-label={m.statistics}>
                <a class="jump" href="#projects">{m.byProject}</a>
                <a class="jump" href="#versions">{m.byVersion}</a>
                <a class="jump" href="#options">{m.byType}</a>
                <a class="jump" href="#duplicates">{m.duplicates}</a>
                <a class="jump" href="#missing" onclick={() => (type = "")}>
                    {m.missingOptions}
                    <span class="count">{ui.number(data.missing.length)}</span>
                </a>
            </nav>
            <div class="panels">
                <section id="projects">
                    <h2>{m.byProject}</h2>
                    <select aria-label={m.byProject} bind:value={version}>
                        <option value="">{m.allVersions}</option>
                        {#each data.versions as game (game)}<option value={game}>
                                Minecraft {game}
                            </option>{/each}
                    </select>
                    {@render bars(byProject)}
                </section>
                <section id="versions">
                    <h2>{m.byVersion}</h2>
                    <select aria-label={m.byVersion} bind:value={project}>
                        <option value="">{m.allProjects}</option>
                        {#each data.projects as row (row.name)}<option value={row.name}>
                                {row.name}
                            </option>{/each}
                    </select>
                    {@render bars(byVersion)}
                </section>
                <section class="wide" id="options">
                    <h2>{m.byType}</h2>
                    <p>{m.statsOptionsHelp}</p>
                    <select
                        aria-label={m.byType}
                        bind:value={optionKind}
                        onchange={() => (expanded = undefined)}
                    >
                        <option value="">{m.allTypes}</option>
                        <option value="required">{m.required}</option>
                        <option value="suggested">{m.suggested}</option>
                        <option value="missing">{m.missingOptions}</option>
                    </select>
                    <div class="scroll">
                        <table>
                            <thead>
                                <tr>
                                    <th scope="col">{m.type}</th>
                                    {@render columnHeading(m.required, m.requiredShort)}
                                    {@render columnHeading(m.suggested, m.suggestedShort)}
                                    {@render columnHeading(m.missingOptions, m.missingShort)}
                                </tr>
                            </thead>
                            <tbody>
                                {#each rows as row (row.type)}
                                    {const open = $derived(expanded === row.type)}
                                    <tr>
                                        <th scope="row">
                                            <div class="type-name">
                                                {#if row.required.length || row.suggested.length}
                                                    <button
                                                        class="expand-type"
                                                        aria-expanded={open}
                                                        aria-label={m.byType + " · " + row.type}
                                                        onclick={() =>
                                                            (expanded = open ? undefined : row.type)}
                                                    >
                                                        <ChevronDown size={16} />
                                                    </button>
                                                {/if}
                                                <a data-sveltekit-reload href={browse({ type: row.type })}>
                                                    <code>{row.type}</code>
                                                </a>
                                            </div>
                                        </th>
                                        {#each optionColumns as kind (kind)}
                                            <td>{ui.number(row[kind].length)}</td>
                                        {/each}
                                        <td>
                                            {#if row.missing}
                                                <a href="#missing" onclick={() => (type = row.type)}>
                                                    {ui.number(row.missing)}
                                                </a>
                                            {:else}
                                                {ui.number(0)}
                                            {/if}
                                        </td>
                                    </tr>
                                    {#if open}
                                        <tr class="option-values">
                                            <td colspan="4">
                                                {#each optionColumns as kind (kind)}
                                                    {#if row[kind].length}
                                                        <strong>{m[kind]}</strong>
                                                        <ul aria-label={m[kind]}>
                                                            {#each row[kind] as value (value)}
                                                                <li>
                                                                    <code>
                                                                        {displayValue(value, m.unknown)}
                                                                    </code>
                                                                </li>
                                                            {/each}
                                                        </ul>
                                                    {/if}
                                                {/each}
                                            </td>
                                        </tr>
                                    {/if}
                                {/each}
                            </tbody>
                            <tfoot>
                                <tr>
                                    <th scope="row">{m.total}</th><td>{ui.number(totals.required)}</td>
                                    <td>{ui.number(totals.suggested)}</td><td>{ui.number(totals.missing)}</td>
                                </tr>
                            </tfoot>
                        </table>
                    </div>
                </section>
                <section id="duplicates">
                    <h2>
                        {m.duplicates}
                        <span class="count">
                            {ui.number(showFolded ? data.folded.length : data.duplicates.length)}
                        </span>
                    </h2>
                    <select aria-label={m.duplicates} bind:value={showFolded}>
                        <option value={false}>{m.acrossProjects}</option>
                        <option value={true}>{m.foldedRules}</option>
                    </select>
                    <div class="scroll links">
                        {#if showFolded}
                            {#each data.folded as row (row)}
                                <a
                                    data-sveltekit-reload
                                    href={browse({ name: row.name, strict: "1", project: row.project })}
                                >
                                    <span>{row.name}<small>{row.project}</small></span>
                                    <strong>{ui.number(row.count)}</strong>
                                </a>
                            {/each}
                        {:else}
                            {#each data.duplicates as row (row.name)}
                                <a data-sveltekit-reload href={browse({ name: row.name, strict: "1" })}>
                                    <span>{row.name}<small>{row.owners.join(" · ")}</small></span>
                                    <strong>{ui.number(row.owners.length)}</strong>
                                </a>
                            {/each}
                        {/if}
                    </div>
                </section>
                <section id="missing">
                    <h2>{m.missingOptions} <span class="count">{ui.number(missing.length)}</span></h2>
                    <select aria-label={m.missingOptions} bind:value={type}>
                        <option value="">{m.allTypes}</option>
                        {#each data.types.filter((row) => row.missing) as row (row.type)}<option
                                value={row.type}
                            >
                                {row.type}
                            </option>{/each}
                    </select>
                    <div class="scroll links">
                        {#each missing as rule (rule.id)}
                            <a data-sveltekit-reload href={rulePath(rule.id)}>
                                <span>
                                    {rule.name}<small>
                                        {rule.project} · {rule.type}{rule.games ? " · " + rule.games : ""}
                                    </small>
                                </span>
                                <ArrowUpRight size={16} />
                            </a>
                        {/each}
                    </div>
                </section>
            </div>
        </main>
    {/snippet}
</InfoPage>

<style>
    tbody a {
        position: relative;
        z-index: 1;
    }

    .back,
    .scroll a {
        display: flex;
        align-items: center;
        justify-content: space-between;
        gap: 10px;
    }

    main {
        max-width: 1120px;
        margin-block: 24px 40px;
        font-variant-numeric: tabular-nums;
    }

    .back {
        width: fit-content;
        font-weight: 600;
        margin-bottom: 16px;
        color: var(--muted);
    }

    .back:hover {
        color: var(--ink);
    }

    h1 {
        font-size: 32px;
    }

    h2 {
        font-size: 18px;
        letter-spacing: -0.025em;
        font-weight: 700;
    }

    .count {
        vertical-align: middle;
        margin-left: 4px;
    }

    p,
    dt,
    small {
        color: var(--muted);
    }

    p {
        margin-top: 6px;
        font-size: 14px;
    }

    .summary,
    .panels {
        display: grid;
        gap: 16px;
        grid-template-columns: repeat(2, minmax(0, 1fr));
    }

    .summary {
        grid-template-columns: repeat(4, minmax(0, 1fr));
        margin-block: 22px 16px;
    }

    section,
    .summary div {
        padding: 18px 20px;
        border-radius: var(--radius-panel);
        border: 1px solid var(--line);
        box-shadow: var(--shadow);
        background: var(--surface);
        scroll-margin-top: calc(var(--bar) + 16px);
    }

    nav {
        display: flex;
        flex-wrap: wrap;
        gap: 6px;
        margin-bottom: 16px;
    }

    nav .jump {
        display: inline-flex;
        align-items: center;
        min-height: 36px;
        padding: 6px 12px;
        border-radius: var(--radius-control);
        background: var(--wash);
        color: var(--brand);
        font-weight: 650;
        font-size: 13px;
    }

    nav .jump:hover,
    nav .jump:focus-visible {
        background: var(--tint);
    }

    section:target {
        border-color: var(--check);
    }

    .wide {
        grid-column: 1 / -1;
    }

    dt {
        font-size: 14px;
        font-weight: 600;
    }

    dd {
        font-size: 28px;
        font-weight: 730;
        letter-spacing: -0.045em;
    }

    select,
    .scroll {
        margin-top: 12px;
    }

    .scroll {
        max-height: 360px;
        overflow: auto;
        scrollbar-width: thin;
        scrollbar-color: var(--line) transparent;
    }

    .scroll a {
        font-size: 14px;
        font-weight: 600;
        padding: 10px;
        overflow-wrap: anywhere;
    }

    small {
        display: block;
        font-size: 13px;
        font-weight: 450;
        margin-top: 2px;
    }

    .bars a {
        position: relative;
        padding-block: 12px;
    }

    i {
        position: absolute;
        bottom: 0;
        left: 0;
        height: 3px;
        min-width: 3px;
        background: var(--check);
        border-radius: 2px;
    }

    .wide .scroll {
        scrollbar-gutter: stable;
        isolation: isolate;
    }

    table {
        width: 100%;
        table-layout: fixed;
        border-collapse: collapse;
        font-size: 14px;
        overflow-wrap: anywhere;
    }

    th,
    td {
        text-align: right;
        padding: 10px;
    }

    .short-label {
        display: none;
    }

    thead th,
    tfoot th,
    tfoot td {
        z-index: 2;
    }

    thead th {
        position: sticky;
        top: 0;
        background: var(--field);
    }

    tfoot th,
    tfoot td {
        position: sticky;
        bottom: 0;
        background: var(--field);
        font-weight: 700;
    }

    th:first-child {
        text-align: left;
        width: 40%;
    }

    .wide select {
        max-width: 320px;
    }

    .type-name {
        display: flex;
        align-items: center;
        gap: 8px;
    }

    .type-name a {
        min-width: 0;
        overflow-wrap: anywhere;
    }

    tbody tr {
        position: relative;
    }

    .expand-type::after {
        content: "";
        position: absolute;
        inset: 0;
        cursor: pointer;
    }

    .expand-type {
        display: grid;
        place-items: center;
        flex: none;
        width: 30px;
        height: 32px;
        margin: -6px 0 -6px -5px;
        border-radius: var(--radius-small);
        color: var(--muted);
    }

    .expand-type:hover,
    .expand-type[aria-expanded="true"] {
        background: var(--tint);
        color: var(--ink);
    }

    .expand-type:focus-visible {
        outline-offset: -2px;
    }

    .expand-type[aria-expanded="true"] :global(svg) {
        transform: rotate(180deg);
    }

    .option-values ul + strong {
        display: block;
        margin-top: 14px;
    }

    .option-values td {
        text-align: left;
        background: var(--wash);
        padding: 12px;
        overflow-wrap: anywhere;
    }

    .option-values ul {
        margin: 10px 0 0;
        padding: 0;
        list-style: none;
        display: flex;
        flex-wrap: wrap;
        gap: 6px;
    }

    .option-values li {
        min-width: 0;
        padding: 3px 7px;
        border-radius: var(--radius-small);
        background: var(--field);
        border: 1px solid var(--line);
    }

    th code {
        font-size: 13px;
        font-weight: 500;
    }

    .option-values code {
        white-space: pre-wrap;
        font-size: 13px;
    }

    .scroll table a {
        display: inline;
        padding: 4px 0;
        text-decoration: underline;
        text-underline-offset: 3px;
    }

    tr + tr,
    .links a + a {
        border-top: 1px solid var(--line);
    }

    .scroll a:hover,
    .scroll a:focus-visible {
        background: var(--wash);
    }

    .scroll a:focus-visible {
        outline-offset: -3px;
    }

    tbody tr:has(.expand-type:hover, .expand-type:focus-visible) {
        background: var(--wash);
    }

    @media (max-width: 760px) {
        .summary {
            grid-template-columns: repeat(2, minmax(0, 1fr));
            gap: 10px;
        }

        .panels {
            grid-template-columns: minmax(0, 1fr);
        }

        .summary div,
        section {
            padding: 14px;
        }

        .scroll {
            max-height: 320px;
        }

        table {
            font-size: 12px;
        }

        .type-name {
            gap: 4px;
        }

        th,
        td {
            padding: 9px 4px;
        }

        th:first-child {
            width: 35%;
        }

        th code {
            font-size: 11px;
        }
    }

    @media (max-width: 500px) {
        .full-label {
            display: none;
        }

        .short-label {
            display: inline;
        }
    }
</style>
