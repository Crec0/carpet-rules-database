<script lang="ts">
    import "../app.css";
    import { page } from "$app/state";
    let { children } = $props();
</script>

<svelte:head>
    {#if page.route.id !== "/rule/[id]"}
        <meta content="Carpet Rules Database" property="og:site_name" />
    {/if}
</svelte:head>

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
