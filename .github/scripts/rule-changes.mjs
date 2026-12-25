import { execFileSync } from "node:child_process";
import { appendFileSync, readFileSync } from "node:fs";
import { isDeepStrictEqual } from "node:util";
import { readProjects } from "../../frontend/src/lib/projects.ts";
import { identifyRules } from "../../frontend/src/lib/server/rule-ids.ts";
import { applyOptions } from "../../frontend/src/lib/server/rule-options.ts";
import { foldRules, prepareRules } from "../../frontend/src/lib/catalog.ts";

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
    return new Map(
        cards.map(({ variants, ...rule }) => [
            JSON.stringify([projectName(rule.repo), rule.name]),
            [rule, ...(variants ?? [])].sort((a, b) => a.id.localeCompare(b.id))
        ])
    );
}

export function changes(before, after) {
    let added = 0;
    let updated = 0;
    let removed = 0;
    for (const [key, definitions] of after) {
        if (!before.has(key)) added++;
        else if (!isDeepStrictEqual(before.get(key), definitions)) updated++;
    }
    for (const key of before.keys()) if (!after.has(key)) removed++;
    return { added, updated, removed };
}

if (import.meta.main) {
    const { BASE_SHA, GITHUB_OUTPUT } = process.env;
    const current = snapshot((file) => readFileSync("data/" + file, "utf8"));
    let message = `Initial deployment of ${current.size} rules. No earlier baseline available.`;
    if (BASE_SHA) {
        try {
            const previous = snapshot((file) =>
                execFileSync("git", ["show", BASE_SHA + ":data/" + file], {
                    encoding: "utf8",
                    maxBuffer: 64 * 1024 * 1024,
                    stdio: ["ignore", "pipe", "pipe"]
                })
            );
            const { added, updated, removed } = changes(previous, current);
            message = `${added} added, ${updated} updated, ${removed} removed`;
        } catch {
            // Older deployments used a different schema without rule-options.toml.
            console.warn("::warning::Could not compare the previous catalog.");
            const files = execFileSync("git", ["diff", "--name-only", BASE_SHA, "HEAD"], {
                encoding: "utf8"
            });
            const count = files.split("\n").filter(Boolean).length;
            message = `${count} files changed. The previous rule format cannot be compared.`;
        }
    }
    appendFileSync(GITHUB_OUTPUT, `total=${current.size}\nchanges=${message}\n`);
}
