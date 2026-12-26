import type { Rule, Rules } from "./types";
import { descriptionText, searchTerms, ruleSearch } from "./rule-search";

export interface Filters {
    ruleId: string;
    nameFilter: string;
    strictMatch: boolean;
    descriptionFilter: string;
    minecraftFilter: string[];
    projectFilter: string[];
    categoryFilter: string[];
    typeFilter: string[];
}

const versionOrder = new Intl.Collator("en", { numeric: true });
const labelOrder = new Intl.Collator("en", { sensitivity: "base" });

export function normalizeCategories(values: string[] | null) {
    const categories = new Set<string>();
    for (const value of values ?? []) {
        for (const part of value.split(",")) {
            const category = part.trim().toUpperCase();
            if (category) {
                categories.add(category);
            }
        }
    }
    return [...categories];
}

export function matchingLabels(labels: string[], query: string) {
    const term = query.trim().toLowerCase();
    return labels.filter((label) => label.toLowerCase().includes(term));
}

export function filterRules(rules: Rules, filters: Filters, projectName: (repo: string) => string) {
    const search = ruleSearch(filters.nameFilter, filters.strictMatch);
    const ranks = new Map<Rule, number>();
    const descriptions = filters.descriptionFilter.toLowerCase().split("|");
    const selectedProjects = new Set(filters.projectFilter);
    const selectedCategories = new Set(filters.categoryFilter);
    const selectedVersions = new Set(filters.minecraftFilter);
    const selectedTypes = new Set(filters.typeFilter);
    const matchesVersion = (version: string) => selectedVersions.has(version);
    const matches: Rules = [];
    const versions = new Set<string>();
    const projects = new Set<string>();
    const categories = new Set<string>();
    const types = new Set<string>();

    for (const rule of rules) {
        if (filters.ruleId && rule.id !== filters.ruleId && rule.legacyId !== filters.ruleId) {
            continue;
        }
        const rank = search?.(rule) ?? 0;
        if (rank === Infinity) {
            continue;
        }
        // Existing shared URLs can still narrow results with a description-only filter.
        if (filters.descriptionFilter) {
            const text = descriptionText(rule);
            if (!descriptions.some((term) => text.includes(term))) {
                continue;
            }
        }

        const project = projectName(rule.repo);
        const inProject = !selectedProjects.size || selectedProjects.has(project);
        const inCategory =
            !selectedCategories.size || rule.categories?.some((category) => selectedCategories.has(category));
        const inVersion =
            !selectedVersions.size ||
            rule.source?.minecraft.some(matchesVersion) ||
            rule.releases.some((release) => release.minecraft.some(matchesVersion));

        const inType = !selectedTypes.size || selectedTypes.has(rule.type);

        // Each list ignores its own selection so users can switch or add choices.
        if (inProject && inCategory && inVersion) {
            types.add(rule.type);
        }
        if (inProject && inCategory && inType) {
            for (const release of rule.releases) {
                for (const version of release.minecraft) {
                    versions.add(version);
                }
            }
            for (const version of rule.source?.minecraft ?? []) {
                versions.add(version);
            }
        }
        if (inVersion && inCategory && inType) {
            projects.add(project);
        }
        if (inVersion && inProject && inType) {
            for (const category of rule.categories ?? []) {
                categories.add(category);
            }
        }

        if (inProject && inCategory && inVersion && inType) {
            matches.push(rule);
            if (search) {
                ranks.set(rule, rank);
            }
        }
    }
    if (search) {
        matches.sort((a, b) => ranks.get(a)! - ranks.get(b)!);
    }
    return {
        rules: matches,
        versions: [...versions].sort((a, b) => versionOrder.compare(b, a)),
        projects: [...projects].sort(labelOrder.compare),
        types: [...types].sort(labelOrder.compare),
        categories: [...categories].sort(labelOrder.compare)
    };
}

export function emptyFilters() {
    return readFilters(new URLSearchParams(), (repo) => repo);
}

export function readFilters(
    params: Pick<URLSearchParams, "get" | "getAll">,
    projectName: (repo: string) => string
): Filters {
    const projects = params.getAll("project");
    const repositories = params.getAll("repo").map(projectName);
    return {
        ruleId: params.get("rule") ?? "",
        nameFilter: params.getAll("name").join("|"),
        strictMatch: params.get("strict") === "1",
        descriptionFilter: params.getAll("description").join("|"),
        minecraftFilter: [...new Set(params.getAll("minecraft").filter(Boolean))],
        typeFilter: [...new Set(params.getAll("type").filter(Boolean))],
        projectFilter: [...new Set([...projects, ...repositories])],
        categoryFilter: normalizeCategories(params.getAll("category"))
    };
}

export function filterParams(filters: Filters) {
    const params = new URLSearchParams();
    function appendAll(key: string, values: string[]) {
        for (const value of values) {
            params.append(key, value);
        }
    }

    if (filters.ruleId) {
        params.set("rule", filters.ruleId);
    }
    appendAll("name", searchTerms(filters.nameFilter));
    if (filters.strictMatch && params.has("name")) {
        params.set("strict", "1");
    }
    appendAll("description", filters.descriptionFilter.split("|").filter(Boolean));
    appendAll("minecraft", filters.minecraftFilter);
    appendAll("project", filters.projectFilter);
    appendAll("category", filters.categoryFilter);
    appendAll("type", filters.typeFilter);
    return params;
}
