<script lang="ts">
    import { onMount, tick, untrack } from "svelte";
    import { goto } from "$app/navigation";
    import { page } from "$app/state";
    import { AppState, filterKinds } from "#lib/app-state.svelte.js";
    import { readFilters } from "#lib/filters.js";
    import { startAnalytics, track, trackRule } from "#lib/analytics.js";
    import { searchTerms } from "#lib/rule-search.js";
    import { pageSize, type BrowsePage } from "#lib/catalog.js";
    import { rulePath } from "#lib/share.js";
    import { origin, site } from "#lib/site.js";
    import Search from "lucide-svelte/icons/search";
    import TriangleAlert from "lucide-svelte/icons/triangle-alert";
    import Sliders from "lucide-svelte/icons/sliders-horizontal";
    import ChevronLeft from "lucide-svelte/icons/chevron-left";
    import ChevronRight from "lucide-svelte/icons/chevron-right";
    import X from "lucide-svelte/icons/x";
    import SiteTools from "./SiteTools.svelte";
    import SiteTitle from "./SiteTitle.svelte";
    import PageJump from "./PageJump.svelte";
    import AppSidebar from "./AppSidebar.svelte";
    import SearchField from "./SearchField.svelte";
    import Rule from "./Rule.svelte";
    import Variants from "./Variants.svelte";
    import Chart from "lucide-svelte/icons/chart-column";
    import SiteFooter from "./SiteFooter.svelte";

    let { data, sharedTitle }: { data: BrowsePage; sharedTitle?: string } = $props();
    const app = new AppState(untrack(() => data));
    const ui = $derived(app.ui);
    const m = $derived(ui.m);
    $effect(() => {
        document.documentElement.lang = ui.tag;
    });
    const controller = new AbortController();
    let dialog: HTMLDialogElement;
    let search: ReturnType<typeof SearchField>;
    let controls: HTMLDivElement;
    let showFilters = $state(false);
    let mounted = $state(false);
    const defaultBrowse = $derived(!app.query && app.perPage === pageSize);
    const path = (number: number) => (number === 1 ? "/" : `/page/${number}/`);
    const shared = $derived(app.filters.ruleId === data.sharedId ? sharedTitle : undefined);
    const canonical = $derived(origin + (shared ? rulePath(app.filters.ruleId) : path(app.currentPage)));

    onMount(() => {
        app.filters = readFilters(page.url.searchParams, app.projectName);
        if (data.sharedId) {
            app.filters.ruleId = data.sharedId;
        }
        app.loadLanguage();
        if (app.query) {
            app.currentPage = 1;
        }
        // Let SvelteKit finish hydration before rewriting legacy filter URLs.
        tick().then(() => (mounted = true));
        startAnalytics();
        if (data.sharedId) {
            trackRule("shared", data.rules[0]);
        }
        const desktop = matchMedia("(min-width: 901px)");
        const close = () => {
            if (desktop.matches) {
                dialog.close();
            }
        };
        desktop.addEventListener("change", close);
        // Some mobile keyboards shrink only the visual viewport, leaving fixed
        // controls behind the keyboard. Ignore zooming and desktop resizing.
        const viewport = window.visualViewport;
        function positionControls() {
            const inset =
                viewport && viewport.scale === 1 && !desktop.matches
                    ? Math.max(0, window.innerHeight - viewport.height - viewport.offsetTop)
                    : 0;
            controls.style.setProperty("--keyboard-inset", inset + "px");
        }
        positionControls();
        viewport?.addEventListener("resize", positionControls);
        viewport?.addEventListener("scroll", positionControls);
        return () => {
            viewport?.removeEventListener("resize", positionControls);
            viewport?.removeEventListener("scroll", positionControls);
            desktop.removeEventListener("change", close);
            controller.abort();
        };
    });

    function clearSearch() {
        app.filters.nameFilter = "";
        search.focus();
    }

    function prepareSearch() {
        if (app.status === "idle") {
            void app.load(controller.signal);
        }
    }

    $effect(() => {
        if (!mounted) {
            return;
        }
        const needsBrowseIndex = !shared && (data.sharedId || !defaultBrowse);
        if (app.language !== "en_US" || needsBrowseIndex) {
            prepareSearch();
        }
    });

    const searchQuery = $derived.by(() => {
        const terms = searchTerms(app.filters.nameFilter);
        return terms.join("|").toLowerCase();
    });
    $effect(() => {
        if (app.status !== "ready" || !searchQuery) {
            return;
        }
        const timer = setTimeout(() => {
            track("search/rules", { results: app.total, empty: app.total === 0 });
        }, 750);
        return () => clearTimeout(timer);
    });

    function browseTarget() {
        if (shared) {
            return rulePath(app.filters.ruleId, new URLSearchParams(app.query));
        }
        if (defaultBrowse) {
            return path(app.currentPage);
        }
        return app.query ? "/?" + app.query : "/";
    }

    let previous: string | undefined;
    $effect(() => {
        if (!mounted) {
            return;
        }
        const key = app.query + "|" + app.perPage;
        if (app.status === "failed") {
            app.currentPage = data.number;
        } else if (previous !== undefined && previous !== key) {
            app.currentPage = 1;
        }
        previous = app.status === "failed" && app.query ? "" : key;
        const target = browseTarget();
        if (data.sharedId && !shared && app.status === "failed") {
            location.replace(target);
            return;
        }
        untrack(() => {
            // Shallow navigation leaves page.url pointing at the original page.
            if (location.pathname + location.search !== target) {
                void goto(target, { shallow: true, replace: true, state: page.state });
            }
        });
    });

    function turnPage(event: MouseEvent, number: number) {
        if (app.status !== "ready" || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) {
            return;
        }
        event.preventDefault();
        jumpToPage(number);
    }

    function jumpToPage(number: number) {
        if (app.status === "idle" || app.status === "failed") {
            location.assign(path(number));
            return;
        }
        app.currentPage = number;
        track("browse/page", { page: number, perPage: app.perPage, filtered: !!app.query });
        window.scrollTo({ top: 0, behavior: "instant" });
    }

    function shortcut(event: KeyboardEvent) {
        if (event.key !== "/" || event.ctrlKey || event.metaKey || event.altKey) {
            return;
        }
        const editing = event.target instanceof HTMLInputElement || event.target instanceof HTMLSelectElement;
        if (dialog.open || editing) {
            return;
        }

        event.preventDefault();
        search.focus();
    }
</script>

<svelte:head>
    <title>{shared ? shared + " | " + m.title : m.title}</title>
    <meta property="og:url" content={canonical} />
    <meta
        property="og:image"
        content={shared ? canonical + "card.png" : origin + "/android-chrome-512x512.png"}
    />
    <meta property="og:image:alt" content={shared ?? m.title} />
    {#if shared}
        <meta property="og:image:type" content="image/png" />
        <meta property="og:image:width" content="1200" />
        <meta property="og:image:height" content="630" />
        <meta name="twitter:card" content="summary_large_image" />
        <meta name="twitter:image" content={canonical + "card.png"} />
        <link rel="canonical" href={canonical} />
    {:else}
        <meta name="description" content={m.meta} />
        <meta property="og:title" content={m.title} />
        <meta property="og:description" content={m.meta} />
    {/if}
</svelte:head>
<svelte:window onkeydown={shortcut} />

{#snippet pageControl(next: number, label: string, backward: boolean)}
    {#if (defaultBrowse || app.status === "failed") && next >= 1 && next <= app.pages}
        <a
            class="icon"
            aria-label={label}
            href={path(next)}
            data-sveltekit-reload
            onclick={(event) => turnPage(event, next)}
        >
            {#if backward}<ChevronLeft size={17} />{:else}<ChevronRight size={17} />{/if}
        </a>
    {:else}
        <button
            type="button"
            class="icon"
            aria-label={label}
            disabled={next < 1 || next > app.pages || app.status !== "ready"}
            onclick={(event) => turnPage(event, next)}
        >
            {#if backward}<ChevronLeft size={17} />{:else}<ChevronRight size={17} />{/if}
        </button>
    {/if}
{/snippet}

{#snippet pageSizePicker()}
    <select
        aria-label={m.pageSize}
        bind:value={app.perPage}
        disabled={app.status === "loading" || app.status === "failed"}
    >
        {#each site.pageSizes as n (n)}
            <option value={n}>{ui.format("perPage", { count: n })}</option>
        {/each}
    </select>
{/snippet}

{#snippet pager()}
    <nav class="pager" aria-label={m.pages}>
        {@render pageControl(app.currentPage - 1, m.previous, true)}
        <PageJump
            {ui}
            current={app.currentPage}
            pages={app.pages}
            enabled={app.status !== "loading"}
            jump={jumpToPage}
        >
            {@render pageControl(app.currentPage + 1, m.next, false)}
        </PageJump>
    </nav>
{/snippet}

<header class="topbar">
    <div class="frame top-inner">
        <SiteTitle label={m.home} />
        <div class="browse-controls" bind:this={controls}>
            <SearchField
                bind:this={search}
                onfocus={prepareSearch}
                label={app.filters.strictMatch ? m.strictMatch : m.search}
                clearLabel={m.clearSearch}
                strictLabel={m.strictMatch}
                bind:strict={app.filters.strictMatch}
                placeholder={app.filters.strictMatch ? m.strictMatch : m.placeholder}
                bind:value={app.filters.nameFilter}
            />
            <button
                class="mobile-filter"
                onclick={() => {
                    showFilters = true;
                    dialog.showModal();
                }}
                aria-haspopup="dialog"
                title={m.filters}
                aria-label={app.activeCount ? m.filters + " (" + ui.number(app.activeCount) + ")" : m.filters}
            >
                <Sliders size={17} />
                {#if app.activeCount}<span class="count">{ui.number(app.activeCount)}</span>{/if}
            </button>
        </div>
        <SiteTools
            {ui}
            languages={app.initial.languages}
            language={app.language}
            select={(code) => app.setLanguage(code)}
        />
    </div>
    {#if mounted && app.status === "loading"}
        <div class="loading" role="progressbar" aria-label={m.loading}></div>
    {/if}
</header>

<div class="frame workspace">
    <aside aria-label={m.filters}><AppSidebar {app} /></aside>
    <dialog bind:this={dialog} aria-label={m.filters}>
        {#if showFilters}<AppSidebar {app} close={() => dialog.close()} />{/if}
    </dialog>
    <main>
        <div class="toolbar">
            <div class="result-title">
                <h1 aria-live="polite">{ui.count(app.total)}</h1>
                <a
                    class="icon"
                    href="/statistics/"
                    data-sveltekit-reload
                    aria-label={m.statistics}
                    title={m.statistics}
                >
                    <Chart size={18} /><span>{m.statistics}</span>
                </a>
            </div>
            {#if app.total > 0}
                <div class="page-options">
                    {@render pageSizePicker()}
                    {@render pager()}
                </div>
            {/if}
        </div>
        {#if app.status === "failed"}
            <div class="notice warning" role="alert">
                <TriangleAlert size={19} aria-hidden="true" />
                <span>{m.loadError}</span>
                <button onclick={() => app.load(controller.signal)}>{m.retry}</button>
            </div>
        {/if}
        {#if app.activeCount}
            <div class="active-filters" role="group" aria-label={m.filters}>
                {#if searchQuery}
                    <button
                        class="tag remove"
                        aria-label={m.clearSearch}
                        onclick={clearSearch}
                    >
                        <Search size={14} />
                        {#if app.filters.strictMatch}<span>{m.strictMatch}</span>{/if}
                        <strong>{app.filters.nameFilter}</strong>
                        <X size={14} />
                    </button>
                {/if}
                {#if app.filters.ruleId}
                    <button
                        class="tag remove"
                        aria-label={ui.format("remove", { value: m.shared })}
                        onclick={() => (app.filters.ruleId = "")}
                    >
                        {m.shared}
                        <X size={14} />
                    </button>
                {/if}
                {#each filterKinds as filter (filter)}
                    {#each app.filters[`${filter}Filter`] as value (value)}
                        {const label = $derived(filter === "minecraft" ? "Minecraft" : m[filter])}
                        <button
                            class="tag remove"
                            aria-label={ui.format("remove", { value: label + " " + value })}
                            onclick={() => app.toggle(filter, value)}
                        >
                            <span>{label}</span>
                            <strong>{value}</strong>
                            <X size={14} />
                        </button>
                    {/each}
                {/each}
                {#if app.filters.descriptionFilter}
                    <button
                        class="tag remove"
                        aria-label={ui.format("remove", { value: app.filters.descriptionFilter })}
                        onclick={() => (app.filters.descriptionFilter = "")}
                    >
                        {ui.format("description", { value: app.filters.descriptionFilter })}
                        <X size={14} />
                    </button>
                {/if}
                <button class="text-button" onclick={() => app.reset()}>{m.reset}</button>
            </div>
        {/if}
        {#if app.status === "loading" && app.query && !shared}
            <p class="notice" role="status">{m.searching}</p>
        {:else if app.total === 0}
            <div class="empty">
                <Search size={28} />
                <h2>{m.noRules}</h2>
                <p>{m.tryAgain}</p>
                {#if app.filters.strictMatch && searchQuery}
                    <button
                        class="primary"
                        onclick={() => {
                            app.filters.strictMatch = false;
                            search.focus();
                        }}
                    >
                        {m.broadenSearch}
                    </button>
                {:else if searchQuery}
                    <button class="primary" onclick={clearSearch}>{m.clearSearch}</button>
                {:else}
                    <button class="primary" onclick={() => app.reset()}>{m.clearFilters}</button>
                {/if}
            </div>
        {:else}
            <div class="rules">
                {#each app.visible as rule (rule.id)}
                    <Rule {rule} {app}>
                        {#if rule.variants?.length}
                            <Variants variants={rule.variants} {app} />
                        {/if}
                    </Rule>
                {/each}
            </div>
            <footer>
                <span>
                    {ui.format("range", {
                        start: app.start + 1,
                        end: app.start + app.visible.length,
                        total: app.total
                    })}
                </span>
                {@render pageSizePicker()}
                {@render pager()}
            </footer>
        {/if}
    </main>
</div>
<SiteFooter {ui} />

<style>
    .result-title {
        display: flex;
        align-items: center;
        gap: 10px;
    }

    .result-title a {
        height: 36px;
        min-width: 36px;
        gap: 7px;
        padding-inline: 10px;
        font-size: 13px;
        font-weight: 650;
    }

    @media (max-width: 1150px) {
        .result-title a {
            padding-inline: 0;
        }

        .result-title a span {
            display: none;
        }
    }
</style>
