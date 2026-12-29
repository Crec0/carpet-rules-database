import { execFileSync } from "node:child_process";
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
        `total=${current.total}\nchanges<<${delimiter}\n${message}\n${delimiter}\n`
    );
}
