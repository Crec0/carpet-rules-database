import { execFileSync } from "node:child_process";

const catalog = "data/parsed_data.json";

function git(...args: string[]) {
    return execFileSync("git", args, {
        encoding: "utf8",
        maxBuffer: 64 * 1024 * 1024,
        stdio: ["ignore", "pipe", "ignore"]
    }).trim();
}

// Follow changes to the database only. New variants, translations and releases
// for an existing rule should leave the last-addition date unchanged.
export function lastAddition(history: string[], read: (sha: string) => string, shallow: boolean) {
    let newer: Set<string> | undefined;
    let date = "";
    for (const entry of history) {
        const [sha, timestamp] = entry.split(" ");
        const rows: { repo: string; name: string }[] = JSON.parse(read(sha));
        const names = new Set(rows.map((row) => JSON.stringify([row.repo, row.name])));
        if (newer) {
            for (const name of newer) {
                if (!names.has(name)) {
                    return date;
                }
            }
        }
        newer = names;
        date = timestamp;
    }
    return !shallow && newer?.size ? date : "";
}

export function buildInfo() {
    let commit = "";
    let lastAdded = "";
    try {
        commit = git("rev-parse", "HEAD");
        const history = git("log", "--first-parent", "--format=%H %cI", "--", ":/" + catalog);
        if (history) {
            lastAdded = lastAddition(
                history.split(/\r?\n/),
                (sha) => git("show", sha + ":" + catalog),
                git("rev-parse", "--is-shallow-repository") === "true"
            );
        }
    } catch {
        // Archives and partial clones can lack Git metadata or older catalogs.
    }
    return { commit, lastAdded };
}
