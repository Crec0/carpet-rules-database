<script lang="ts">
    import "../app.css";
    let { children } = $props();
</script>

<div class="site">
    {@render children()}
</div>

<style>
    .site {
        display: flex;
        flex-direction: column;
        min-height: 100svh;
        padding-bottom: var(--controls-height, 0px);
    }
</style>
