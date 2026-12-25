<script lang="ts">
    import { tick } from "svelte";
    import type { UI } from "#lib/i18n/index.js";
    import type { Rule } from "#lib/types.js";
    import { localTime, relativeTime } from "#lib/publication-time.js";
    import { releasesByMinecraft, versionRanges } from "#lib/catalog.js";
    import { trackLink, trackRule } from "#lib/analytics.js";
    import ChevronRight from "lucide-svelte/icons/chevron-right";
    import X from "lucide-svelte/icons/x";

    let {
        rule,
        games,
        versions,
        allVersions,
        ui
    }: {
        ui: UI;
        rule: Rule;
        games: string[];
        versions: string[];
        allVersions: string[];
    } = $props();
    const m = $derived(ui.m);
    const id = $props.id();
    let panel: HTMLDialogElement;
    let now = $state<number | null>(null);
    let localVersion = $state("");
    let expanded = $state.raw<Rule["releases"][number] | null>(null);
    const count = $derived(
        versions.length
            ? rule.releases.filter((r) => r.minecraft.some((version) => versions.includes(version))).length
            : rule.releases.length
    );
    const ordered = $derived(releasesByMinecraft(rule.releases, versions));
    const filterable = $derived(now !== null && games.length > 1 && ordered.length > 5);
    const releases = $derived(
        localVersion ? ordered.filter((r) => r.minecraft.includes(localVersion)) : ordered
    );

    const active = $derived(now !== null);
    $effect(() => {
        if (!active) return;
        const timer = setInterval(() => (now = Date.now()), 60_000);
        return () => clearInterval(timer);
    });

    async function open(event: MouseEvent) {
        // Native command buttons also open the prerendered list without JavaScript.
        event.preventDefault();
        now = Date.now();
        localVersion = "";
        expanded = null;
        // Mount the close button before the browser moves focus into the dialog.
        await tick();
        panel.showModal();
        trackRule(rule.source ? "source" : "releases", rule);
        panel.scrollTop = 0;
    }
</script>

<button class="details-trigger" commandfor={id} command="show-modal" onclick={open} aria-haspopup="dialog">
    {rule.source ? m.viewSource : m.viewReleases}
    {#if rule.releases.length}<span class="count">{ui.number(count)}</span>{/if}
    <ChevronRight size={16} />
</button>

<dialog
    class="release-dialog"
    {id}
    bind:this={panel}
    closedby="any"
    onclose={() => (now = null)}
    aria-labelledby={id + "-heading"}
>
    {#if active}
        {@render contents()}
    {:else}
        <!-- Native command buttons still work on static pages without scripting. -->
        <noscript>{@render contents()}</noscript>
    {/if}
</dialog>

{#snippet contents()}
    <div class="dialog-heading">
        <h2 id={id + "-heading"}>{rule.name}</h2>
        <form method="dialog"><button class="icon" aria-label={m.close}><X size={18} /></button></form>
    </div>
    {#if rule.source}
        <h3>{m.sourceOnly}</h3>
        <a
            href={rule.source.url}
            target="_blank"
            rel="noreferrer"
            onclick={(event) => trackLink(event.currentTarget, rule, false)}
        >
            {rule.source.revision.slice(0, 8)} ↗
        </a>
        {#if games.length}<p>Minecraft {versionRanges(games, allVersions)}</p>{/if}
    {:else if rule.releases.length}
        <div class="release-controls">
            <h3 id={id + "-releases"}>{ui.format("releases", { count: releases.length })}</h3>
            {#if filterable}
                <select
                    aria-label={m.findRelease}
                    bind:value={localVersion}
                    onchange={() => (expanded = null)}
                >
                    <option value="">{m.allVersions}</option>
                    {#each games as game}<option value={game}>Minecraft {game}</option>{/each}
                </select>
            {/if}
        </div>
        <div class={["release-list", { filterable }]}>
            <table aria-labelledby={id + "-releases"}>
                <thead>
                    <tr>
                        <th scope="col">{m.version}</th>
                        <th scope="col">Minecraft</th>
                        <th scope="col">{m.published}</th>
                    </tr>
                </thead>
                <tbody>
                    {#each releases as release (release)}
                        {const timestamp = $derived(release.published ? Date.parse(release.published) : NaN)}
                        {const exact = $derived(
                            active && Number.isFinite(timestamp) ? localTime(timestamp) : ""
                        )}
                        <tr>
                            <th scope="row">
                                {#if release.url}
                                    <a
                                        href={release.url}
                                        target="_blank"
                                        rel="noreferrer"
                                        onclick={(event) => trackLink(event.currentTarget, rule, true)}
                                    >
                                        {release.version}
                                    </a>
                                {:else}
                                    {release.version}
                                {/if}
                            </th>
                            <td>{localVersion || versionRanges(release.minecraft, allVersions)}</td>
                            <td>
                                {#if release.published && Number.isFinite(timestamp)}
                                    {#if now === null}
                                        <time datetime={release.published}>
                                            {release.published.slice(0, 10)}
                                        </time>
                                    {:else}
                                        <button
                                            class="published-time"
                                            aria-expanded={expanded === release}
                                            onclick={() => (expanded = expanded === release ? null : release)}
                                        >
                                            <time datetime={release.published} title={exact}>
                                                {relativeTime(timestamp, now, ui.relative, m.now)}
                                            </time>
                                        </button>
                                    {/if}
                                {:else}
                                    <span aria-label={m.unknown}>—</span>
                                {/if}
                            </td>
                        </tr>
                        {#if expanded === release && exact}
                            <tr class="exact-time">
                                <td colspan="3"><time datetime={release.published}>{exact}</time></td>
                            </tr>
                        {/if}
                    {/each}
                </tbody>
            </table>
        </div>
    {/if}
{/snippet}
