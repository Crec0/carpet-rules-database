import { appendFileSync, readFileSync } from "node:fs";
import { isDeepStrictEqual } from "node:util";
import { readProjects } from "../../frontend/src/lib/projects.ts";
import { identifyRules } from "../../frontend/src/lib/server/rule-ids.ts";
import { applyOptions } from "../../frontend/src/lib/server/rule-options.ts";
import { foldRules, prepareRules } from "../../frontend/src/lib/catalog.ts";

export function snapshot(read) {
    const projects = Object.fromEntries(readProjects(read("repos.toml")));
    const projectName = (repo) => projects[repo]?.name ?? repo;
    const rules = identifyRules(JSON.parse(read("parsed_data.json")));
    const cards = foldRules(
        prepareRules(applyOptions(rules, read("rule-options.toml"), projects)),
        projectName
    );
    const projectsByName = new Map();
    for (const { variants = [], ...rule } of cards) {
        const project = projectName(rule.repo);
        if (!projectsByName.has(project)) {
            projectsByName.set(project, new Map());
        }
        const entries = [rule, ...variants].sort((a, b) => a.id.localeCompare(b.id));
        projectsByName.get(project).set(rule.name, entries);
    }
    return { projects: projectsByName, total: cards.length };
}

export function changes(before, after) {
    const projects = new Set([...before.projects.keys(), ...after.projects.keys()]);
    const lines = [];
    for (const project of [...projects].sort()) {
        const previous = before.projects.get(project) ?? new Map();
        const current = after.projects.get(project) ?? new Map();
        let added = 0;
        let modified = 0;
        for (const [name, entries] of current) {
            if (!previous.has(name)) {
                added++;
            } else if (!isDeepStrictEqual(previous.get(name), entries)) {
                modified++;
            }
        }
        const deleted = [...previous.keys()].filter((name) => !current.has(name)).length;
        if (modified || added || deleted) {
            lines.push(`${project} => M: ${modified}, A: ${added}, D: ${deleted}`);
        }
    }
    return lines.join("\n") || "No rule changes.";
}

export function deployedChanges(previous, current) {
    if (!previous) {
        return "No previous deployment to compare.";
    }
    let baseline;
    try {
        baseline = snapshot(previous);
    } catch {
        console.warn("::warning::Could not read the deployed catalog.");
        return "Previous catalog unavailable.";
    }
    return changes(baseline, current);
}

if (import.meta.main) {
    const current = snapshot((file) => readFileSync("data/" + file, "utf8"));
    const previous = (file) => readFileSync("previous/data/" + file, "utf8");
    const message = deployedChanges(process.env.DEPLOYED_SHA ? previous : null, current);
    const delimiter = crypto.randomUUID();
    appendFileSync(
        process.env.GITHUB_OUTPUT,
        `total=${current.total}\nchanges<<${delimiter}\n${message}\n${delimiter}\n`
    );
}
