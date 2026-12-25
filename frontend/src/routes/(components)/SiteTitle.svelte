<script lang="ts">
    let { label }: { label: string } = $props();
</script>

<a class="brand" href="/" aria-label={label} data-sveltekit-reload>
    <img src="/logo.png" alt="" width="40" height="40" />
    <span>Carpet <strong>Rules</strong></span>
</a>
