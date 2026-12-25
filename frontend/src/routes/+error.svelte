<script lang="ts">
    import { page } from "$app/state";
    import ErrorPage from "./(components)/ErrorPage.svelte";
</script>

<ErrorPage status={page.status} />
