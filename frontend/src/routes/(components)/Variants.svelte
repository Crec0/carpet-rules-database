<script lang="ts">
    import { tick } from "svelte";
    import ChevronRight from "lucide-svelte/icons/chevron-right";
    import X from "lucide-svelte/icons/x";
    import type { Rules } from "#lib/types.js";
    import type { AppState } from "#lib/app-state.svelte.js";
    import { rulePath } from "#lib/share.js";
    import { supportedVersions, versionRanges } from "#lib/catalog.js";
    import Rule from "./Rule.svelte";

    let { variants, app }: { variants: Rules; app: AppState } = $props();
    const id = $props.id();
    const m = $derived(app.ui.m);
    let panel: HTMLDialogElement;
    let active = $state(false);

    async function open(event: MouseEvent) {
        event.preventDefault();
        active = true;
        await tick();
        panel.showModal();
        panel.scrollTop = 0;
    }
</script>

<button
    class="details-trigger variants-trigger"
    commandfor={id}
    command="show-modal"
    onclick={open}
    aria-haspopup="dialog"
>
    {m.otherVariants} <span class="count">{app.ui.number(variants.length)}</span>
    <ChevronRight size={16} />
</button>
<dialog
    class="variants"
    {id}
    bind:this={panel}
    closedby="any"
    aria-labelledby={id + "-title"}
    onclose={() => (active = false)}
>
    <div class="dialog-heading">
        <h2 id={id + "-title"}>{m.otherVariants}</h2>
        <form method="dialog"><button class="icon" aria-label={m.close}><X size={18} /></button></form>
    </div>
    {#if active}
        {#each variants as rule (rule.id)}
            <Rule {rule} {app} />
        {/each}
    {:else}
        <noscript>
            {#each variants as rule (rule.id)}
                <a href={rulePath(rule.id)}>
                    {rule.name} · {versionRanges(supportedVersions(rule), app.initial.versions)}
                </a>
            {/each}
        </noscript>
    {/if}
</dialog>

<style>
    .variants {
        margin: auto;
        width: min(650px, 100% - 24px);
        height: fit-content;
        max-height: 88dvh;
        padding: 0 14px 14px;
        overscroll-behavior: contain;
        background: var(--paper);
        border-radius: var(--radius-panel);
        border: 1px solid var(--line);
    }

    .dialog-heading {
        background: var(--paper);
        border-bottom: 0;
        padding-block: 12px;
    }

    .variants :global(.rule-card) {
        height: auto;
    }

    .variants :global(.rule-card + .rule-card) {
        margin-top: 12px;
    }

    a {
        display: block;
        padding: 12px;
        text-decoration: underline;
    }
</style>
