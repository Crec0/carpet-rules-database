import rawRules from "../../../../data/parsed_data.json?raw";
import catalog from "../../../../data/repos.toml?raw";
import options from "../../../../data/rule-options.toml?raw";
import { createHash } from "node:crypto";
import { identifyRules } from "./rule-ids";
import { applyOptions } from "./rule-options";
import { readProjects } from "../projects";
import { filterRules, readFilters } from "../filters";
import {
    availableLanguages,
    foldRules,
    prepareRules,
    packRules,
    pageSize,
    type BrowsePage,
    type RuleCard
} from "../catalog";
import { rulePreview } from "../share";
import type { Rule } from "../types";
import { error } from "@sveltejs/kit";

const repositories = Object.fromEntries(readProjects(catalog));
export const projectName = (repo: string) => repositories[repo]?.name ?? repo;
// Apply website-only options after generating stable links from the original data.
const rules = prepareRules(applyOptions(identifyRules(JSON.parse(rawRules)), options, repositories));
export const cards = foldRules(rules, projectName);
export const languages = availableLanguages(rules);
export const { categories, projects, types, versions } = filterRules(
    rules,
    readFilters(new URLSearchParams(), projectName),
    projectName
);
export const searchIndex = JSON.stringify(packRules(rules));
const hash = createHash("sha256").update(searchIndex);
const revision = hash.digest("hex").slice(0, 12);
export const pageCount = Math.ceil(cards.length / pageSize);
const byId = new Map(rules.map((rule) => [rule.id, rule]));
export const ruleEntries = () => Array.from(byId.keys(), (id) => ({ id }));

export function sharedRule(id: string) {
    const rule = byId.get(id);
    if (!rule) {
        error(404, "Rule not found");
    }
    return { rule, preview: rulePreview(rule, projectName(rule.repo), versions) };
}

function english({ translations, legacyId, ...rule }: Rule) {
    return rule;
}

export function browsePage(number: number, shared?: (typeof rules)[number]): BrowsePage {
    const start = (number - 1) * pageSize;
    // The full index carries translations. Avoid duplicating them in the initial English HTML.
    const page: RuleCard[] = [];
    if (shared) {
        page.push(english(shared));
    } else {
        for (const { variants, ...rule } of cards.slice(start, start + pageSize)) {
            page.push({ ...english(rule), variants: variants?.map(english) });
        }
    }
    return {
        number,
        total: cards.length,
        indexSize: rules.length,
        rules: page,
        sharedId: shared?.id,
        repositories,
        projects,
        categories,
        types,
        versions,
        languages,
        revision
    };
}
