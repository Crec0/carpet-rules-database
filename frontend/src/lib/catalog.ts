import type { Rule, Rules } from "./types";
import { normalizeCategories } from "./filters";
import { site } from "./site";

export const pageSize = site.pageSize;

export function parsePageNumber(value: string, pages: number): number | null {
    if (!/^[1-9]\d*$/.test(value)) {
        return null;
    }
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
    if (value === "") {
        return '""';
    }
    if (value === "\0") {
        return "\\u0000";
    }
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
    if (!Number.isFinite(n) || Number.isInteger(n) || Math.fround(n) !== n) {
        return text;
    }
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
    if (rule.type !== "float" && rule.type !== "double") {
        return rule;
    }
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

function languageLabel(code: string) {
    const tag = code.replace("_", "-");
    try {
        const names = new Intl.DisplayNames([tag], { type: "language" });
        return names.of(tag) ?? code;
    } catch {
        // Minecraft also has language codes outside the browser's locale registry.
        return code;
    }
}

export function availableLanguages(rules: Rules) {
    const codes = new Set<string>();
    for (const rule of rules) {
        for (const text of rule.translations ?? []) {
            codes.add(text.language);
        }
    }
    codes.delete("en_US");
    const ordered = ["en_US", ...Array.from(codes).sort()];
    return ordered.map((code) => ({ code, label: languageLabel(code) }));
}

function gamesInPublicationOrder(rule: Rule) {
    return rule.source?.minecraft ?? rule.releases.flatMap((release) => release.minecraft);
}

function translationFor(rule: Rule, language: string, versions: string[]) {
    const texts = rule.translations?.filter((text) => text.language === language);
    if (!texts?.length) {
        return;
    }

    for (const game of gamesInPublicationOrder(rule)) {
        if (versions.length && !versions.includes(game)) {
            continue;
        }
        const match = texts.find((text) => text.minecraft.includes(game));
        if (match) {
            return match;
        }
    }
    return texts.find((text) => !text.minecraft.length);
}

export function localizeRules(rules: Rules, language: string, versions: string[]): Rules {
    if (language === "en_US") {
        return rules;
    }
    return rules.map((rule) => {
        const text = translationFor(rule, language, versions);
        if (!text) {
            return rule;
        }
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
        if (group) {
            group.push(rule);
        } else {
            groups.set(key, [rule]);
        }
    }
    return Array.from(groups.values(), (group) => {
        if (group.length === 1) {
            return group[0];
        }
        const ranked = group.map((rule) => ({
            rule,
            game: supportedVersions(rule, selected)[0] ?? ""
        }));
        ranked.sort((a, b) => newestGameFirst(a.game, b.game));
        const [latest, ...older] = ranked;
        return { ...latest.rule, variants: older.map((item) => item.rule) };
    });
}

// Keep publication order intact for the project link and for ties between game versions.
export function releasesByMinecraft(releases: Release[], selected: string[] = []) {
    const visible: Release[] = [];
    for (const release of releases) {
        const minecraft = selectedGames(release.minecraft, selected);
        if (selected.length && !minecraft.length) {
            continue;
        }
        visible.push({ ...release, minecraft });
    }
    return visible.sort((a, b) => newestGameFirst(a.minecraft[0] ?? "", b.minecraft[0] ?? ""));
}

function selectedGames(games: Iterable<string>, selected: string[]) {
    const visible: string[] = [];
    for (const game of games) {
        if (!selected.length || selected.includes(game)) {
            visible.push(game);
        }
    }
    return visible.sort(newestGameFirst);
}

export function supportedVersions(rule: Rule, selected: string[] = []) {
    const games = new Set(gamesInPublicationOrder(rule));
    return selectedGames(games, selected);
}

// Use the full descending release list. Filtered options can hide unsupported gaps.
export function versionRanges(games: string[], allVersions: string[]) {
    const supported = new Set(games);
    const ranges: string[] = [];
    for (let i = 0; i < allVersions.length; i++) {
        const newest = allVersions[i];
        if (!supported.has(newest)) {
            continue;
        }
        while (i + 1 < allVersions.length && supported.has(allVersions[i + 1])) {
            i++;
        }
        const oldest = allVersions[i];
        ranges.push(newest === oldest ? newest : `${newest}–${oldest}`);
    }
    return ranges.join(", ");
}

export function publicationFor(rule: Rule, selected: string[] = []) {
    return rule.releases.find((release) => {
        if (!release.url) {
            return false;
        }
        if (!selected.length) {
            return true;
        }
        return release.minecraft.some((game) => selected.includes(game));
    });
}

// Thousands of rules share the same publication links and compatibility lists.
export function packRules(rules: Rules): SearchIndex {
    const releases: Release[] = [];
    const ids = new Map<string, number>();
    function releaseId(release: Release) {
        const key = JSON.stringify(release);
        const existing = ids.get(key);
        if (existing !== undefined) {
            return existing;
        }

        const id = releases.length;
        ids.set(key, id);
        releases.push(release);
        return id;
    }

    const packed = rules.map((rule) => ({
        ...rule,
        releases: rule.releases.map(releaseId)
    }));
    return { releases, rules: packed };
}

export function unpackRules(index: SearchIndex): Rules {
    return index.rules.map((rule) => ({
        ...rule,
        releases: rule.releases.map((id) => index.releases[id])
    }));
}
