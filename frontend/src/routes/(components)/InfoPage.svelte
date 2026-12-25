<script lang="ts">
    import { onMount, type Snippet } from "svelte";
    import { browserLanguage, createUI, saveLanguage, type UI } from "#lib/i18n/index.js";
    import { startAnalytics } from "#lib/analytics.js";
    import type { BrowsePage } from "#lib/catalog.js";
    import SiteTitle from "./SiteTitle.svelte";
    import SiteTools from "./SiteTools.svelte";
    import SiteFooter from "./SiteFooter.svelte";

    let {
        page,
        languages,
        children
    }: {
        page: "about" | "statistics";
        languages: BrowsePage["languages"];
        children: Snippet<[UI]>;
    } = $props();
    let language = $state("en_US");
    const ui = $derived(createUI(language));
    $effect(() => {
        document.documentElement.lang = ui.tag;
    });
    onMount(() => {
        language = browserLanguage(languages.map((item) => item.code));
        startAnalytics();
    });
</script>

<svelte:head>
    <title>{ui.m[page]} | {ui.m.title}</title>
    <meta name="description" content={page === "about" ? ui.m.aboutIntro : ui.m.statsHelp} />
</svelte:head>

<header class="topbar">
    <div class="frame top-inner" style:gap={page === "about" ? "8px" : "10px"}>
        <SiteTitle label={ui.m.home} />
        <SiteTools
            {ui}
            {language}
            {languages}
            select={(code) => {
                language = code;
                saveLanguage(code);
            }}
        />
    </div>
</header>
{@render children(ui)}
<SiteFooter {ui} />

<style>
    .top-inner {
        display: flex;
        justify-content: space-between;
    }
</style>
