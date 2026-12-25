<script lang="ts">
    import RuleBrowser from "../../(components)/RuleBrowser.svelte";
    import type { PageData } from "./$types";
    let { data }: { data: PageData } = $props();
</script>

<RuleBrowser {data} sharedTitle={data.sharedTitle} />
