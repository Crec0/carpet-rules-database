<script lang="ts">
    import { repository } from "#lib/site.js";
    import Languages from "lucide-svelte/icons/languages";
    import ThemeSwitcher from "#lib/components/ThemeSwitcher.svelte";
    import type { BrowsePage } from "#lib/catalog.js";
    import type { UI } from "#lib/i18n/index.js";

    let {
        ui,
        languages,
        language,
        select
    }: {
        ui: UI;
        languages: BrowsePage["languages"];
        language: string;
        select: (value: string) => void;
    } = $props();
    const m = $derived(ui.m);
</script>

<div class="tools">
    <div class="language-picker" title={m.language}>
        <Languages size={19} aria-hidden="true" />
        <select
            aria-label={m.language}
            value={language}
            onchange={(event) => select(event.currentTarget.value)}
        >
            {#each languages as item (item.code)}
                <option value={item.code} lang={item.code.replace("_", "-")}>{item.label}</option>
            {/each}
        </select>
    </div>
    <a class="icon" href={repository} title="GitHub" aria-label="GitHub">
        <svg width="20" height="20" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">
            <use href="/providers.svg#github" />
        </svg>
    </a>
    <ThemeSwitcher label={m.theme} />
</div>
