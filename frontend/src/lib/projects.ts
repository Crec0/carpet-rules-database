import { parse } from "smol-toml";
import * as v from "valibot";

const project = v.object({
    "display-name": v.string(),
    repository: v.string(),
    "jar-publisher": v.string(),
    "repository-host": v.optional(v.string())
});
const catalogSchema = v.object({
    carpet: v.optional(project),
    "carpet-extension": v.optional(v.array(project), [])
});

export function readProjects(toml: string) {
    const catalog = v.parse(catalogSchema, parse(toml));
    const projects = new Map<string, { name: string; url: string }>();
    for (const entry of [catalog.carpet, ...catalog["carpet-extension"]]) {
        if (!entry) continue;
        const host = entry["repository-host"] ?? entry["jar-publisher"];
        const domain = host === "gitlab" ? "gitlab.com" : host === "codeberg" ? "codeberg.org" : "github.com";
        const repo = entry["repository"];
        projects.set(repo, { name: entry["display-name"], url: `https://${domain}/${repo}` });
    }
    return projects;
}
