<script lang="ts">
    import type { Snippet } from "svelte";
    import CornerDownLeft from "lucide-svelte/icons/corner-down-left";
    import { parsePageNumber } from "#lib/catalog.js";
    import type { UI } from "#lib/i18n/index.js";

    let {
        ui,
        current,
        pages,
        enabled,
        jump,
        children
    }: {
        ui: UI;
        current: number;
        pages: number;
        enabled: boolean;
        jump: (page: number) => void;
        children: Snippet;
    } = $props();
    let input: HTMLInputElement;
    let draft = $derived(String(current));
    const editing = $derived(draft !== String(current));

    function reset() {
        draft = String(current);
        input.setCustomValidity("");
    }

    function submit(event: SubmitEvent) {
        event.preventDefault();
        const page = parsePageNumber(draft, pages);
        if (page === null) {
            input.setCustomValidity(ui.format("invalidPage", { count: pages }));
            input.reportValidity();
            return;
        }
        input.blur();
        jump(page);
    }
</script>

<form
    class="page-jump"
    onsubmit={submit}
    onfocusout={(event) => {
        if (!event.currentTarget.contains(event.relatedTarget as Node | null)) {
            reset();
        }
    }}
>
    <input
        bind:this={input}
        type="text"
        inputmode="numeric"
        enterkeyhint="go"
        autocomplete="off"
        aria-label={ui.m.jumpPage}
        title={ui.m.jumpPage}
        disabled={!enabled || pages === 1}
        bind:value={draft}
        oninput={() => input.setCustomValidity("")}
        onfocus={() => input.select()}
        onkeydown={(event) => {
            if (event.key === "Escape") {
                input.blur();
            }
        }}
    />
    <span class="muted">/ {ui.number(pages)}</span>
    {#if editing}
        <button
            class="icon submit-page"
            type="submit"
            aria-label={ui.m.jumpPage}
            title={ui.m.jumpPage}
            onmousedown={(event) => event.preventDefault()}
        >
            <CornerDownLeft size={16} />
        </button>
    {:else}
        {@render children()}
    {/if}
</form>
