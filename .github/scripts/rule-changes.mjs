import { execFileSync } from "node:child_process";
import { appendFileSync, readFileSync } from "node:fs";
import { isDeepStrictEqual } from "node:util";
import { readProjects } from "../../frontend/src/lib/projects.ts";
import { identifyRules } from "../../frontend/src/lib/server/rule-ids.ts";
import { applyOptions } from "../../frontend/src/lib/server/rule-options.ts";
import { foldRules, prepareRules, supportedVersions } from "../../frontend/src/lib/catalog.ts";

// Use the same project names, fallbacks and folding as the website. Each card
// counts once even when its releases or multiple historical variants changed.
export function snapshot(read) {
    const projects = Object.fromEntries(readProjects(read("repos.toml")));
    const projectName = (repo) => projects[repo]?.name ?? repo;
    const rules = identifyRules(JSON.parse(read("parsed_data.json")));
    const cards = foldRules(
        prepareRules(applyOptions(rules, read("rule-options.toml"), projects)),
        projectName
    );
    const definitions = new Map();
    const games = new Set();
    const releases = new Map();
    const support = new Map();
    for (const { variants, ...rule } of cards) {
        const project = projectName(rule.repo);
        const entries = [rule, ...(variants ?? [])].sort((a, b) => a.id.localeCompare(b.id));
        definitions.set(JSON.stringify([project, rule.name]), entries);
        for (const entry of entries) {
            for (const game of supportedVersions(entry)) {
                games.add(game);
                support.set(JSON.stringify([project, game]), { project, game });
            }
            for (const { url, version } of entry.releases) {
                releases.set(JSON.stringify([entry.repo, url, version]), project + " " + version);
            }
        }
    }
    return { definitions, games, releases, support };
}

function difference(before, after) {
    return [...after.keys()].filter((key) => !before.has(key));
}

function ruleLabel(key) {
    return JSON.parse(key).join(" / ");
}

function list(label, items) {
    if (!items.length) {
        return "";
    }
    const shown = items.slice(0, 3).map((item) => {
        const text = item.replace(/\s+/g, " ");
        return text.length > 44 ? text.slice(0, 43) + "…" : text;
    });
    const more = items.length - shown.length;
    return `${label} • ${shown.join(", ")}` + (more ? ` (+${more} more)` : "");
}

function coverage(from, to) {
    const changes = [];
    for (const key of difference(from.support, to.support)) {
        const { project, game } = to.support.get(key);
        // New or removed Minecraft versions already have their own summary lines.
        if (from.games.has(game)) {
            changes.push(project + " " + game);
        }
    }
    return changes;
}

export function changes(before, after) {
    const added = difference(before.definitions, after.definitions);
    const removed = difference(after.definitions, before.definitions);
    const updated = [];
    for (const [key, definitions] of after.definitions) {
        const previous = before.definitions.get(key);
        if (previous && !isDeepStrictEqual(previous, definitions)) {
            updated.push(key);
        }
    }
    if (!added.length && !removed.length && !updated.length) {
        return "No catalog changes.";
    }

    const releases = difference(before.releases, after.releases).map((key) => after.releases.get(key));
    const lines = [
        `${added.length} added, ${updated.length} updated, ${removed.length} removed`,
        list("New Minecraft versions", difference(before.games, after.games)),
        list("Removed Minecraft versions", difference(after.games, before.games)),
        list("New mod releases", releases),
        list("Added", added.map(ruleLabel)),
        list("Removed", removed.map(ruleLabel)),
        list("Updated", updated.map(ruleLabel)),
        list("Support added", coverage(before, after)),
        list("Support removed", coverage(after, before))
    ];
    return lines.filter(Boolean).join("\n");
}

if (import.meta.main) {
    const current = snapshot((file) => readFileSync("data/" + file, "utf8"));
    let message;
    try {
        const previous = snapshot((file) =>
            execFileSync("git", ["show", "HEAD^1:data/" + file], {
                encoding: "utf8",
                maxBuffer: 64 * 1024 * 1024,
                stdio: ["ignore", "pipe", "pipe"]
            })
        );
        message = changes(previous, current);
    } catch {
        message = "The previous commit has no comparable catalog.";
        console.warn("::warning::" + message);
    }
    const delimiter = crypto.randomUUID();
    appendFileSync(
        process.env.GITHUB_OUTPUT,
        `total=${current.definitions.size}\nchanges<<${delimiter}\n${message}\n${delimiter}\n`
    );
}
