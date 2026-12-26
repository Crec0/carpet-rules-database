<script lang="ts">
    import type { UI } from "#lib/i18n/index.js";
    import Package from "lucide-svelte/icons/package";
    import type { Rule } from "#lib/types.js";
    import { trackLink } from "#lib/analytics.js";

    let { href, version, rule, ui }: { ui: UI; href: string; version?: string; rule: Rule } = $props();
    const host = $derived(new URL(href).hostname.replace(/^www\./, ""));
    const source = $derived.by(() => {
        if (host === "gitlab.com") {
            return "GitLab";
        }
        if (host === "codeberg.org") {
            return "Codeberg";
        }
        return "GitHub";
    });
    const publication = $derived.by(() => {
        if (host === "modrinth.com") {
            return "Modrinth";
        }
        if (host === "curseforge.com") {
            return "CurseForge";
        }
        return null;
    });
    const icon = $derived(version === undefined ? source : publication);
    const label = $derived(
        version === undefined
            ? ui.format("source", { provider: source })
            : ui.format("releaseLink", { version, provider: publication ?? source })
    );
</script>

<a
    class="icon"
    {href}
    aria-label={label}
    title={label}
    target="_blank"
    rel="noreferrer"
    onclick={(event) => trackLink(event.currentTarget, rule, version !== undefined)}
>
    {#if icon}
        <svg width="17" height="17" viewBox="0 0 24 24" aria-hidden="true" fill="currentColor">
            <use href={"/providers.svg#" + icon.toLowerCase()} />
        </svg>
    {:else}
        <Package size={17} />
    {/if}
</a>
