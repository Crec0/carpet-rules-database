import type { Rule, Rules } from "./types";
import { normalizeCategories } from "./filters";

export const pageSize = 50;

export function parsePageNumber(value: string, pages: number): number | null {
    if (!/^[1-9]\d*$/.test(value)) return null;
    const number = Number(value);
    return Number.isSafeInteger(number) && number <= pages ? number : null;
}

export type RuleCard = Rule & { variants?: Rules };

export type BrowsePage = {
    sharedId?: string;
    rules: RuleCard[];
    projects: string[];
    categories: string[];
    types: string[];
    versions: string[];
    languages: { code: string; label: string }[];
    repositories: Record<string, { name: string; url: string }>;
    total: number;
    indexSize: number;
    number: number;
    revision: string;
};

type Release = Rule["releases"][number];

export function displayType(type: string) {
    return type.slice(type.lastIndexOf("$") + 1);
}

export function displayValue(value: unknown, unknown: string) {
    if (value === "") return '""';
    if (value === "\0") return "\\u0000";
    return String(value ?? unknown);
}

type SearchIndex = {
    releases: Release[];
    rules: (Omit<Rule, "releases"> & { releases: number[] })[];
};

// A Java float widened to double can print as 0.05000000074505806. Only
// shorten exact binary32 values, using the fewest digits that round-trip.
function floatLabel(text: string) {
    const n = Number(text);
    if (!Number.isFinite(n) || Number.isInteger(n) || Math.fround(n) !== n) return text;
    for (let digits = 1; digits <= 9; digits++) {
        const candidate = Number(n.toPrecision(digits));
        if (Math.fround(candidate) === n) {
            const label = String(candidate);
            return label.length < text.length ? label : text;
        }
    }
    return text;
}

function numericLabels(rule: Rule) {
    if (rule.type !== "float" && rule.type !== "double") return rule;
    return {
        ...rule,
        value: typeof rule.value === "string" ? floatLabel(rule.value) : rule.value,
        options: rule.options && [...new Set(rule.options.map(floatLabel))]
    };
}

export function prepareRules(rules: Rules) {
    const order = new Intl.Collator("en");
    const published = (release: Release) => Date.parse(release.published ?? "") || 0;
    return rules
        .map((rule) => ({
            ...numericLabels(rule),
            categories: normalizeCategories(rule.categories),
            releases: [...rule.releases].sort((a, b) => published(b) - published(a))
        }))
        .sort((a, b) => order.compare(a.name, b.name));
}

export function availableLanguages(rules: Rules) {
    const codes = new Set(rules.flatMap((rule) => rule.translations?.map((text) => text.language) ?? []));
    codes.delete("en_US");
    return ["en_US", ...[...codes].sort()].map((code) => {
        const tag = code.replace("_", "-");
        try {
            const label = new Intl.DisplayNames([tag], { type: "language" }).of(tag);
            return { code, label: label ?? code };
        } catch {
            // Minecraft also has language codes outside the browser's locale registry.
            return { code, label: code };
        }
    });
}

export function localizeRules(rules: Rules, language: string, versions: string[]): Rules {
    if (language === "en_US") return rules;
    return rules.map((rule) => {
        const texts = rule.translations?.filter((text) => text.language === language);
        if (!texts?.length) return rule;
        // Releases are in publication order. Only use translations for a compatible release.
        const games = rule.source?.minecraft ?? rule.releases.flatMap((release) => release.minecraft);
        const text =
            games
                .filter((game) => !versions.length || versions.includes(game))
                .map((game) => texts.find((t) => t.minecraft.includes(game)))
                .find(Boolean) ?? texts.find((t) => !t.minecraft.length);
        if (!text) return rule;
        return {
            ...rule,
            localizedName: text.name || undefined,
            description: text.description || rule.description,
            extras: text.extras ?? rule.extras,
            validators: text.validators ?? rule.validators
        };
    });
}

const gameOrder = new Intl.Collator("en", { numeric: true });
const newestGameFirst = (a: string, b: string) => gameOrder.compare(b, a);

// Filter raw variants first. Map order preserves the first match's search rank,
// while Minecraft version determines which matching definition is shown.
export function foldRules(
    rules: Rules,
    projectName: (repo: string) => string,
    selected: string[] = []
): RuleCard[] {
    const groups = new Map<string, Rules>();
    for (const rule of rules) {
        const key = projectName(rule.repo) + "\0" + rule.name;
        const group = groups.get(key);
        if (group) group.push(rule);
        else groups.set(key, [rule]);
    }
    return Array.from(groups.values(), (group) => {
        if (group.length === 1) return group[0];
        const sorted = group
            .map((rule) => ({ rule, game: supportedVersions(rule, selected)[0] ?? "" }))
            .sort((a, b) => newestGameFirst(a.game, b.game));
        return { ...sorted[0].rule, variants: sorted.slice(1).map((item) => item.rule) };
    });
}

// Keep publication order intact for the project link and for ties between game versions.
export function releasesByMinecraft(releases: Release[], selected: string[] = []) {
    return releases
        .map((release) => ({
            ...release,
            minecraft: release.minecraft
                .filter((game) => !selected.length || selected.includes(game))
                .sort(newestGameFirst)
        }))
        .filter((release) => !selected.length || release.minecraft.length)
        .sort((a, b) => newestGameFirst(a.minecraft[0] ?? "", b.minecraft[0] ?? ""));
}

export function supportedVersions(rule: Rule, selected: string[] = []) {
    const games = rule.source?.minecraft ?? rule.releases.flatMap((release) => release.minecraft);
    return [...new Set(games)]
        .filter((game) => !selected.length || selected.includes(game))
        .sort(newestGameFirst);
}

// Use the full descending release list. Filtered options can hide unsupported gaps.
export function versionRanges(games: string[], allVersions: string[]) {
    const supported = new Set(games);
    const ranges: string[] = [];
    for (let i = 0; i < allVersions.length; i++) {
        const newest = allVersions[i];
        if (!supported.has(newest)) continue;
        while (i + 1 < allVersions.length && supported.has(allVersions[i + 1])) i++;
        const oldest = allVersions[i];
        ranges.push(newest === oldest ? newest : `${newest}–${oldest}`);
    }
    return ranges.join(", ");
}

export function publicationFor(rule: Rule, selected: string[] = []) {
    return rule.releases.find(
        (release) =>
            release.url && (!selected.length || release.minecraft.some((game) => selected.includes(game)))
    );
}

// Thousands of rules share the same publication links and compatibility lists.
export function packRules(rules: Rules): SearchIndex {
    const releases: Release[] = [];
    const ids = new Map<string, number>();
    const packed = rules.map((rule) => ({
        ...rule,
        releases: rule.releases.map((release) => {
            const key = JSON.stringify(release);
            const id = ids.get(key);
            if (id !== undefined) return id;
            ids.set(key, releases.length);
            return releases.push(release) - 1;
        })
    }));
    return { releases, rules: packed };
}

export function unpackRules(index: SearchIndex): Rules {
    return index.rules.map((rule) => ({ ...rule, releases: rule.releases.map((id) => index.releases[id]) }));
}
