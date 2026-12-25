<script lang="ts">
    import Sliders from "lucide-svelte/icons/sliders-horizontal";
    import SearchField from "./SearchField.svelte";
    import X from "lucide-svelte/icons/x";
    import { matchingLabels } from "#lib/filters.js";
    import type { AppState } from "#lib/app-state.svelte.js";

    let { app, close }: { app: AppState; close?: () => void } = $props();
    const ui = $derived(app.ui);
    const m = $derived(ui.m);
    const id = $props.id();
    const filters = $derived(app.filters);
    type ListKind = "category" | "project" | "type";
</script>

{#snippet clear(reset: () => void, label: string)}
    <button class="text-button" aria-label={label} onclick={reset}>{m.clear}</button>
{/snippet}

{#snippet unavailable(kind: ListKind | "minecraft", selected: string[], possible: string[])}
    {#each selected.filter((value) => !possible.includes(value)) as value (value)}
        <button
            class="tag remove"
            onclick={() => app.toggle(kind, value)}
            aria-label={ui.format("remove", { value })}
        >
            <X size={14} />
            {ui.format("noMatches", { value })}
        </button>
    {/each}
{/snippet}

{#snippet list(
    kind: ListKind,
    possible: string[],
    title: string,
    label: string,
    placeholder: string,
    clearLabel: string,
    clearSearch: string,
    empty: string
)}
    {const key = $derived(`${kind}Filter` as const)}
    {const query = $derived(`${kind}Query` as const)}
    {const selected = $derived(filters[key])}
    {const items = $derived(matchingLabels(possible, app[query]))}
    <div class="field">
        <div class="field-header">
            <label for={id + "-" + kind}>{title}</label>
            {#if selected.length}
                <span class="count">{ui.number(selected.length)}</span>
                {@render clear(() => {
                    filters[key] = [];
                    app[query] = "";
                }, clearLabel)}
            {/if}
        </div>
        <SearchField id={id + "-" + kind} bind:value={app[query]} {placeholder} clearLabel={clearSearch} />
        <div class="choices" role="group" aria-label={label}>
            {@render unavailable(kind, selected, possible)}
            {#each items as value (value)}
                <label class={["choice", { selected: selected.includes(value) }]}>
                    <input
                        type="checkbox"
                        checked={selected.includes(value)}
                        onchange={() => app.toggle(kind, value)}
                    />
                    <span class={{ category: kind === "category" }}>{value}</span>
                </label>
            {:else}
                <p class="empty-options">{empty}</p>
            {/each}
        </div>
    </div>
{/snippet}

<div class="filter-panel">
    <div class="panel-title">
        <Sliders size={17} />
        <h2>{m.filters}</h2>
        <button
            class="text-button"
            onclick={() => app.reset()}
            disabled={!app.activeCount &&
                !filters.strictMatch &&
                !app.categoryQuery &&
                !app.projectQuery &&
                !app.typeQuery}
        >
            {m.reset}
        </button>
        {#if close}<button class="icon" aria-label={m.closeFilters} onclick={close}>
                <X size={20} />
            </button>{/if}
    </div>
    <div class="filter-body">
        <div class="field">
            <div class="field-header">
                <span id={id + "-versions"}>{m.versions}</span>
                {#if filters.minecraftFilter.length}
                    <span class="count">{ui.number(filters.minecraftFilter.length)}</span>
                    {@render clear(() => (filters.minecraftFilter = []), m.clearVersions)}
                {/if}
            </div>
            <div class="version-choices" role="group" aria-labelledby={id + "-versions"}>
                {@render unavailable("minecraft", filters.minecraftFilter, app.facets.versions)}
                {#each app.facets.versions as version (version)}
                    <button
                        aria-pressed={filters.minecraftFilter.includes(version)}
                        onclick={() => app.toggle("minecraft", version)}
                    >
                        {version}
                    </button>
                {:else}
                    <p class="empty-options">{m.noVersions}</p>
                {/each}
            </div>
        </div>
        {@render list(
            "project",
            app.facets.projects,
            m.project,
            m.projects,
            m.searchProjects,
            m.clearProjects,
            m.clearProjectSearch,
            m.noProjects
        )}
        {@render list(
            "category",
            app.facets.categories,
            m.category,
            m.categories,
            m.searchCategories,
            m.clearCategories,
            m.clearCategorySearch,
            m.noCategories
        )}
        {@render list(
            "type",
            app.facets.types,
            m.type,
            m.type,
            m.searchTypes,
            m.clearTypes,
            m.clearTypeSearch,
            m.noTypes
        )}
    </div>
    {#if close}
        <div class="apply"><button class="primary" onclick={close}>{ui.count(app.total, true)}</button></div>
    {/if}
</div>
