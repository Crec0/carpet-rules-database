import { parse } from "smol-toml";
import * as v from "valibot";
import { normalizeCategories } from "../filters";
import type { Rules } from "../types";

const label = v.pipe(v.string(), v.trim(), v.nonEmpty());
const choices = v.optional(v.pipe(v.array(v.string()), v.nonEmpty()));
const entry = v.strictObject({
    type: label,
    name: v.optional(label),
    category: v.optional(v.pipe(label, v.toUpperCase())),
    required: choices,
    suggested: choices,
    whitelist: v.optional(v.array(label)),
    blacklist: v.optional(v.array(label))
});
const schema = v.strictObject({ options: v.optional(v.array(entry), []) });

export function applyOptions(rules: Rules, text: string, projects: Record<string, { name: string }>): Rules {
    const parsed = v.safeParse(schema, parse(text));
    if (!parsed.success) {
        const issue = parsed.issues[0];
        const path = issue.path?.map((part) => part.key).join(".") ?? "";
        throw new Error(`rule-options.toml ${path} ${issue.message}`);
    }
    const known = new Set(Object.entries(projects).flatMap(([repo, project]) => [repo, project.name]));
    const entries = parsed.output.options
        .map((item, index) => {
            const where = `rule-options.toml entry ${index + 1} (${item.type})`;
            const options = item.required ?? item.suggested;
            if (!options || (item.required && item.suggested)) {
                throw new Error(where + " needs exactly one of required or suggested");
            }
            if (new Set(options).size !== options.length)
                throw new Error(where + " contains duplicate options");
            for (const project of [...(item.whitelist ?? []), ...(item.blacklist ?? [])]) {
                if (!known.has(project)) throw new Error(where + " references unknown project " + project);
            }
            return { ...item, options };
        })
        .sort((a, b) => Number(!!b.name) - Number(!!a.name) || Number(!!b.category) - Number(!!a.category));

    return rules.map((rule) => {
        if (rule.options?.length) return rule;
        const categories = normalizeCategories(rule.categories);
        const matches = (project: string) => project === rule.repo || project === projects[rule.repo]?.name;
        const entry = entries.find(
            (item) =>
                item.type === rule.type &&
                (!item.name || item.name === rule.name) &&
                (!item.category || categories.includes(item.category)) &&
                (!item.whitelist || item.whitelist.some(matches)) &&
                !item.blacklist?.some(matches)
        );
        if (!entry) return rule;
        return { ...rule, options: entry.options, strict: !!entry.required };
    });
}
