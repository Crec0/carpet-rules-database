<script lang="ts">
    import Sun from "lucide-svelte/icons/sun";
    import Moon from "lucide-svelte/icons/moon";
    let { label }: { label: string } = $props();

    function toggleMode() {
        const dark = document.documentElement.classList.toggle("dark");
        // Keep existing visitors' preferences across the upgrade.
        try {
            localStorage.setItem("mode-watcher-mode", dark ? "dark" : "light");
        } catch {
            /* Storage may be disabled. */
        }
    }
</script>

<button class="icon theme" onclick={toggleMode} title={label} aria-label={label}>
    <Moon class="moon" size={19} />
    <Sun class="sun" size={19} />
</button>
