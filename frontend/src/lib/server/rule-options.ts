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
    default: v.optional(v.string()),
    required: choices,
    suggested: choices,
    whitelist: v.optional(v.array(label)),
    blacklist: v.optional(v.array(label))
});
const schema = v.strictObject({ options: v.optional(v.array(entry), []) });

function specificity(item: v.InferOutput<typeof entry>) {
    const nameWeight = item.name ? 2 : 0;
    const categoryWeight = item.category ? 1 : 0;
    return nameWeight + categoryWeight;
}

export function applyOptions(rules: Rules, text: string, projects: Record<string, { name: string }>): Rules {
    const parsed = v.safeParse(schema, parse(text));
    if (!parsed.success) {
        const issue = parsed.issues[0];
        const path = issue.path?.map((part) => part.key).join(".") ?? "";
        throw new Error(`rule-options.toml ${path} ${issue.message}`);
    }
    const known = new Set(Object.entries(projects).flatMap(([repo, project]) => [repo, project.name]));
    const entries = parsed.output.options.map((item, index) => {
        const where = `rule-options.toml entry ${index + 1} (${item.type})`;
        const options = item.required ?? item.suggested;
        if (item.required && item.suggested) {
            throw new Error(where + " cannot combine required and suggested");
        }
        if (!options && item.default === undefined) {
            throw new Error(where + " needs default, required or suggested");
        }
        if (options && new Set(options).size !== options.length) {
            throw new Error(where + " contains duplicate options");
        }
        for (const project of [...(item.whitelist ?? []), ...(item.blacklist ?? [])]) {
            if (!known.has(project)) {
                throw new Error(where + " references unknown project " + project);
            }
        }
        return { ...item, options };
    });
    entries.sort((a, b) => specificity(b) - specificity(a));

    return rules.map((rule) => {
        const categories = normalizeCategories(rule.categories);
        const matches = (project: string) => project === rule.repo || project === projects[rule.repo]?.name;
        const matching = entries.filter((item) => {
            if (item.type !== rule.type) {
                return false;
            }
            if (item.name && item.name !== rule.name) {
                return false;
            }
            if (item.category && !categories.includes(item.category)) {
                return false;
            }
            if (item.whitelist && !item.whitelist.some(matches)) {
                return false;
            }
            return !item.blacklist?.some(matches);
        });
        const value = matching.find((item) => item.default !== undefined)?.default;
        const result = value === undefined ? rule : { ...rule, value };
        if (rule.options?.length) {
            return result;
        }
        const choices = matching.find((item) => item.options);
        return choices?.options ? { ...result, options: choices.options, strict: !!choices.required } : result;
    });
}
