<script lang="ts">
    import Search from "lucide-svelte/icons/search";
    import X from "lucide-svelte/icons/x";
    import WholeWord from "lucide-svelte/icons/whole-word";

    let {
        value = $bindable(),
        placeholder,
        label,
        clearLabel,
        id,
        strict = $bindable(false),
        strictLabel,
        onfocus
    }: {
        value: string;
        placeholder: string;
        label?: string;
        clearLabel: string;
        id?: string;
        strict?: boolean;
        strictLabel?: string;
        onfocus?: () => void;
    } = $props();
    let input: HTMLInputElement;

    export function focus() {
        input.focus();
    }
</script>

<div class={["search", { "primary-search": strictLabel }]}>
    <Search size={strictLabel ? 19 : 16} />
    <input {id} bind:this={input} aria-label={label} type="search" {placeholder} bind:value {onfocus} />
    {#if value}
        <button
            type="button"
            class="clear-search"
            aria-label={clearLabel}
            title={clearLabel}
            onclick={() => {
                value = "";
                focus();
            }}
        >
            <X size={17} />
        </button>
    {:else if strictLabel}
        <kbd>/</kbd>
    {/if}
    {#if strictLabel}
        <button
            class="strict-search"
            type="button"
            aria-pressed={strict}
            aria-label={strictLabel}
            title={strictLabel}
            onclick={() => (strict = !strict)}
        >
            <WholeWord size={18} />
        </button>
    {/if}
</div>

<style>
    .strict-search {
        display: grid;
        place-items: center;
        flex: none;
        width: 34px;
        height: 32px;
        margin-right: -8px;
        border-radius: var(--radius-small);
    }

    .strict-search:hover {
        background: var(--tint);
        color: var(--ink);
    }

    .strict-search[aria-pressed="true"] {
        background: var(--brand);
        color: var(--surface);
    }
</style>
