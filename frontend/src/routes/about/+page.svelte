<script lang="ts">
    import ArrowLeft from "lucide-svelte/icons/arrow-left";
    import ArrowUpRight from "lucide-svelte/icons/arrow-up-right";
    import PackagePlus from "lucide-svelte/icons/package-plus";
    import MessageSquareWarning from "lucide-svelte/icons/message-square-warning";
    import InfoPage from "../(components)/InfoPage.svelte";
    import type { PageData } from "./$types";

    let { data }: { data: PageData } = $props();
    const repository = "https://github.com/Crec0/carpet-rules-database";
    const issues = repository + "/issues";
</script>

<InfoPage page="about" languages={data.languages}>
    {#snippet children(ui)}
        {const m = $derived(ui.m)}
        <main class="frame">
            <a href="/" class="back" data-sveltekit-reload><ArrowLeft size={16} />{m.browseRules}</a>
            <h1>{m.about}</h1>
            <p>{m.aboutIntro}</p>
            <a href={issues + "?q=is%3Aissue"}>{m.searchIssues}<ArrowUpRight size={16} /></a>

            <section>
                <h2><PackagePlus size={21} />{m.addMod}</h2>
                <ol>
                    <li>{m.modSource}</li>
                    <li>{m.modRelease}</li>
                    <li>{m.modDetails}</li>
                </ol>
                <div class="actions">
                    <a class="primary" href={issues + "/new?template=add-mod.yml"}>
                        {m.requestMod}<ArrowUpRight size={16} />
                    </a>
                    <a href={repository + "/blob/main/README.md#catalog"}>
                        {m.catalogGuide}<ArrowUpRight size={16} />
                    </a>
                </div>
            </section>

            <section>
                <h2><MessageSquareWarning size={21} />{m.reportIssue}</h2>
                <p>{m.reportHelp}</p>
                <a class="primary" href={issues + "/new?template=report-issue.yml"}>
                    {m.reportIssue}<ArrowUpRight size={16} />
                </a>
            </section>
        </main>
    {/snippet}
</InfoPage>

<style>
    .actions,
    h2,
    main a {
        display: flex;
        align-items: center;
        gap: 8px;
    }

    main {
        max-width: 790px;
        margin-block: 28px 44px;
        line-height: 1.65;
    }

    main a {
        width: fit-content;
        font-size: 14px;
        font-weight: 650;
    }

    main a:hover {
        text-decoration: underline;
        text-underline-offset: 3px;
    }

    main a :global(svg),
    h2 :global(svg) {
        flex: none;
    }

    .back,
    p,
    li {
        color: var(--muted);
    }

    h1 {
        margin: 16px 0 6px;
        font-size: 32px;
    }

    h2 {
        font-size: 20px;
        font-weight: 700;
        letter-spacing: -0.025em;
    }

    section {
        margin-top: 20px;
        padding: clamp(16px, 3vw, 26px);
        background: var(--surface);
        border: 1px solid var(--line);
        border-radius: var(--radius-panel);
        box-shadow: var(--shadow);
    }

    p,
    ol {
        margin: 8px 0 16px;
    }

    ol {
        padding-left: 22px;
    }

    li + li {
        margin-top: 6px;
    }

    .actions {
        flex-wrap: wrap;
        gap: 14px 20px;
    }

    .primary {
        height: auto;
        min-height: 40px;
        white-space: normal;
    }
</style>
