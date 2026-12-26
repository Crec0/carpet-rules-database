<script lang="ts">
    import { repository } from "#lib/site.js";
    import { onMount } from "svelte";
    import { localTime, relativeTime } from "#lib/publication-time.js";
    import type { UI } from "#lib/i18n/index.js";

    let { ui }: { ui: UI } = $props();
    const { commit, lastAdded } = __BUILD_INFO__;
    const timestamp = Date.parse(lastAdded);
    let now = $state<number | null>(null);

    onMount(() => {
        if (!lastAdded) {
            return;
        }
        now = Date.now();
        const timer = setInterval(() => (now = Date.now()), 60_000);
        return () => clearInterval(timer);
    });
</script>

<div class="frame site-footer" role="contentinfo">
    <div class="links">
        <a href="/about/">{ui.m.about}</a>
        {#if commit}
            <a href={repository + "/commit/" + commit}>
                {ui.format("build", { sha: commit.slice(0, 7) })}
            </a>
        {/if}
        {#if lastAdded}
            <span>
                {ui.m.lastAdded}
                <time datetime={lastAdded} title={now === null ? lastAdded : localTime(timestamp)}>
                    {now === null
                        ? lastAdded.slice(0, 10)
                        : relativeTime(timestamp, now, ui.relative, ui.m.now)}
                </time>
            </span>
        {/if}
    </div>
    NOT AN OFFICIAL MINECRAFT SERVICE. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT.
</div>

<style>
    .site-footer {
        margin-top: auto;
        border-top: 1px solid var(--line);
        padding: 20px 0 max(24px, env(safe-area-inset-bottom));
        text-align: center;
        text-wrap: balance;
        color: var(--muted);
        font-size: 12px;
        line-height: 1.6;
        letter-spacing: 0.025em;
    }

    .links {
        display: flex;
        flex-wrap: wrap;
        justify-content: center;
        gap: 6px 20px;
        margin-bottom: 10px;
        font-size: 14px;
        letter-spacing: normal;
    }

    a {
        color: var(--text);
        font-weight: 600;
    }

    a:hover,
    time:hover {
        text-decoration: underline;
        text-underline-offset: 3px;
    }
</style>
