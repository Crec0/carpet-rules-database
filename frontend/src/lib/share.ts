import { displayType, displayValue, supportedVersions, versionRanges } from "./catalog";
import type { Rule } from "./types";
import en from "./i18n/en_US.json";

export const site = "https://carpet-rules.crec.dev";

export function rulePath(id: string, params = new URLSearchParams()) {
    const query = new URLSearchParams(params);
    query.delete("rule");
    return `/rule/${id}/` + (query.size ? "?" + query : "");
}

// A static preview represents the whole card, including every compatible release.
export function rulePreview(rule: Rule, project: string, versions: string[]) {
    const value = (item: unknown) => displayValue(item, en.unknown);
    const details: [string, string][] = [
        [en.type, displayType(rule.type)],
        [en.defaultValue, value(rule.value)]
    ];
    if (rule.options?.length)
        details.push([rule.strict ? en.required : en.suggested, rule.options.map(value).join(", ")]);
    if (rule.categories?.length) details.push([en.categories, rule.categories.join(", ")]);
    details.push([en.versions, versionRanges(supportedVersions(rule), versions) || en.unknown]);
    if (rule.validators?.length) details.push([en.validators, rule.validators.join(" • ")]);
    const notes = [rule.description, ...(rule.extras ?? [])].filter((text): text is string => !!text);
    const publication = rule.source
        ? en.sourceOnly
        : en.releases.replace("{count}", String(rule.releases.length));
    const title = `${rule.name} · ${project}`;
    const description = [
        notes[0],
        ...details.map(([key, text]) => `${key}: ${text}`),
        ...notes.slice(1),
        publication
    ]
        .filter(Boolean)
        .join("\n");
    return { title, description, name: rule.name, project, notes, details, publication };
}
