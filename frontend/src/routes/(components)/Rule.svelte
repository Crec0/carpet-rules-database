<script lang="ts">
    import type { Rule } from "#lib/types.js";
    import type { AppState } from "#lib/app-state.svelte.js";
    import Link from "lucide-svelte/icons/link";
    import Check from "lucide-svelte/icons/check";
    import ReleaseDetails from "./ReleaseDetails.svelte";
    import ProviderLink from "./ProviderLink.svelte";
    import {
        displayType,
        displayValue,
        publicationFor,
        supportedVersions,
        versionRanges
    } from "#lib/catalog.js";
    import { trackRule } from "#lib/analytics.js";
    import { rulePath } from "#lib/share.js";
    import OutboundUrl from "./OutboundUrl.svelte";

    let { rule, app, children }: { rule: Rule; app: AppState; children?: import("svelte").Snippet } =
        $props();
    const ui = $derived(app.ui);
    const m = $derived(ui.m);
    const project = $derived(app.initial.repositories[rule.repo]);
    const projectName = $derived(app.projectName(rule.repo));
    const selectedProject = $derived(
        app.filters.projectFilter.length === 1 && app.filters.projectFilter[0] === projectName
    );
    const versions = $derived(app.filters.minecraftFilter);
    const publication = $derived(publicationFor(rule, versions));
    const games = $derived(supportedVersions(rule, versions));
    let copyState = $state<"copy" | "copied" | "copyFailed">("copy");

    async function copyLink() {
        const url = new URL(rulePath(rule.id), location.origin);
        for (const version of versions) {
            url.searchParams.append("minecraft", version);
        }
        try {
            await navigator.clipboard.writeText(url.href);
            copyState = "copied";
            trackRule("copy", rule);
        } catch {
            copyState = "copyFailed";
        }
        setTimeout(() => (copyState = "copy"), 1800);
    }
</script>

<article class="rule-card" id={"rule-" + rule.id}>
    <div class="card-top">
        <button
            class="project-filter"
            aria-pressed={selectedProject}
            title={selectedProject ? m.clearProject : ui.format("filterProject", { project: projectName })}
            onclick={() => app.filterByProject(projectName)}
        >
            {projectName}
            {#if selectedProject}<Check size={14} />{/if}
        </button>
        <div class="card-actions">
            {#if project?.url}
                <ProviderLink {ui} href={project.url} {rule} />
            {/if}
            {#if publication?.url}
                <ProviderLink {ui} href={publication.url} version={publication.version} {rule} />
            {/if}
            <button
                class="icon copy"
                aria-label={m[copyState] + " – " + rule.name}
                title={m[copyState]}
                onclick={copyLink}
            >
                {#if copyState === "copied"}<Check size={17} />{:else}<Link size={16} />{/if}
                {#if copyState !== "copy"}<span role="status">{m[copyState]}</span>{/if}
            </button>
        </div>
    </div>
    <h2>{rule.name}</h2>
    {#if rule.localizedName}<p><strong>{rule.localizedName}</strong></p>{/if}
    {#if rule.description}<p><OutboundUrl text={rule.description} /></p>{/if}
    {#each rule.extras ?? [] as extra, index (index)}
        <p><OutboundUrl text={extra} /></p>
    {/each}
    {#if rule.validators?.length}
        <div class="validators">
            <h3>{rule.validators.length === 1 ? m.validator : m.validators}</h3>
            {#each rule.validators as validator, index (index)}
                <p><OutboundUrl text={validator} /></p>
            {/each}
        </div>
    {/if}
    {#if rule.categories?.length}
        <div class="tags">
            {#each rule.categories as category (category)}
                <button
                    class="tag"
                    aria-pressed={app.filters.categoryFilter.includes(category)}
                    onclick={() => app.toggle("category", category)}
                >
                    {category}
                </button>
            {/each}
        </div>
    {/if}
    <dl class="rule-meta">
        <dt>{m.type}</dt>
        <dd><code title={rule.type}>{displayType(rule.type)}</code></dd>
        {#if rule.options?.length}
            <dt>{rule.strict ? m.required : m.suggested}</dt>
            <dd class="rule-options">
                {#each rule.options as option, index (index)}<code>
                        {displayValue(option, m.unknown)}
                    </code>{/each}
            </dd>
        {/if}
        <dt>{m.defaultValue}</dt>
        <dd><code>{displayValue(rule.value, m.unknown)}</code></dd>
        <dt>{m.versions}</dt>
        <dd class="compatibility">
            <span>{versionRanges(games, app.initial.versions) || m.unknown}</span>
            {#if rule.source}<span class="tag">{m.unpublished}</span>{/if}
        </dd>
    </dl>
    <div class="rule-actions">
        {@render children?.()}
        {#key versions}
            <ReleaseDetails {ui} {rule} {games} {versions} allVersions={app.initial.versions} />
        {/key}
    </div>
</article>
