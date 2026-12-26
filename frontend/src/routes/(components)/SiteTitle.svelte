<script lang="ts">
    import { site } from "#lib/site.js";

    const split = site.shortName.lastIndexOf(" ") + 1;
    let { label }: { label: string } = $props();
</script>

<a class="brand" href="/" aria-label={label} data-sveltekit-reload>
    <img src="/logo.png" alt="" width="40" height="40" />
    <span>{site.shortName.slice(0, split)}<strong>{site.shortName.slice(split)}</strong></span>
</a>
