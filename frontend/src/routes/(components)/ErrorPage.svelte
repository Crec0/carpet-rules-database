<script lang="ts">
    import { onMount } from "svelte";
    import ArrowLeft from "lucide-svelte/icons/arrow-left";
    import RotateCw from "lucide-svelte/icons/rotate-cw";
    import { browserLanguage, createUI, dictionaries } from "#lib/i18n/index.js";
    import ThemeSwitcher from "#lib/components/ThemeSwitcher.svelte";
    import SiteTitle from "./SiteTitle.svelte";
    import SiteFooter from "./SiteFooter.svelte";

    let { status }: { status: number } = $props();
    let language = $state("en_US");
    const ui = $derived(createUI(language));
    const m = $derived(ui.m);
    const title = $derived(status === 404 ? m.notFound : m.pageError);
    onMount(() => {
        language = browserLanguage(Object.keys(dictionaries));
        document.documentElement.lang = ui.tag;
    });
</script>

<svelte:head>
    <title>{status} · {title} | {m.title}</title>
    <meta name="robots" content="noindex" />
</svelte:head>

<header class="frame">
    <SiteTitle label={m.home} />
    <ThemeSwitcher label={m.theme} />
</header>
<main>
    <div class="status">
        <img src="/android-chrome-192x192.png" alt="" width="96" height="96" />
        {status}
    </div>
    <h1>{title}</h1>
    <p>{status === 404 ? m.notFoundHelp : m.pageErrorHelp}</p>
    <div class="actions">
        <a href="/" class="primary" data-sveltekit-reload><ArrowLeft size={17} /> {m.browseRules}</a>
        {#if status !== 404}
            <button class="text-button" onclick={() => location.reload()}>
                <RotateCw size={16} />
                {m.retry}
            </button>
        {/if}
    </div>
</main>
<SiteFooter {ui} />

<style>
    header,
    .status,
    .actions {
        display: flex;
        align-items: center;
    }

    header {
        height: var(--bar);
        justify-content: space-between;
    }

    main {
        display: grid;
        justify-items: center;
        align-content: center;
        text-align: center;
        flex: 1;
        padding: 32px 22px max(48px, 10svh);
        background: radial-gradient(ellipse at center, var(--surface), transparent 70%);
    }

    .status {
        gap: 20px;
        font-size: clamp(72px, 12vw, 108px);
        font-weight: 800;
        letter-spacing: -0.07em;
        line-height: 1;
    }

    .status img {
        width: 0.86em;
        height: auto;
    }

    h1 {
        margin: 24px 0 10px;
        font-size: clamp(24px, 5vw, 36px);
    }

    p {
        color: var(--muted);
        max-width: 40ch;
        text-wrap: balance;
        line-height: 1.6;
    }

    .actions {
        justify-content: center;
        gap: 20px;
        flex-wrap: wrap;
        margin-top: 28px;
    }

    .actions > * {
        gap: 8px;
    }

    a:hover {
        background: var(--ink);
    }
</style>
