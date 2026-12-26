<script lang="ts">
    let { text }: { text: string } = $props();

    function parts(value: string) {
        const result: { label: string; href?: string }[] = [];
        let start = 0;
        for (const match of value.matchAll(
            /\[([^\]]+)\]\((https?:\/\/[^\s)]+)\)|(https?:\/\/[^\s<>()]+[^\s<>().,;])/g
        )) {
            if (match.index > start) {
                result.push({ label: value.slice(start, match.index) });
            }
            result.push({ label: match[1] ?? match[3], href: match[2] ?? match[3] });
            start = match.index + match[0].length;
        }
        if (start < value.length) {
            result.push({ label: value.slice(start) });
        }
        return result;
    }
</script>

{#each parts(text) as part (part)}{#if part.href}<a href={part.href} target="_blank" rel="noreferrer">
            {part.label}
        </a>{:else}{part.label}{/if}{/each}
