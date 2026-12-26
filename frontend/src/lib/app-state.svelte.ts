import { emptyFilters, filterParams, filterRules } from "./filters";
import { searchTerms } from "./rule-search";
import { browserLanguage, createUI, saveLanguage } from "./i18n";
import { track, trackRule } from "./analytics";
import { foldRules, localizeRules, pageSize, unpackRules, type BrowsePage } from "./catalog";
import type { Rules } from "./types";

export const filterKinds = ["minecraft", "project", "category", "type"] as const;

export class AppState {
    constructor(readonly initial: BrowsePage) {
        this.currentPage = initial.number;
        if (initial.sharedId) {
            this.filters.ruleId = initial.sharedId;
        }
    }

    filters = $state(emptyFilters());
    categoryQuery = $state("");
    projectQuery = $state("");
    typeQuery = $state("");
    currentPage = $state(1);
    perPage = $state(pageSize);
    language = $state("en_US");
    readonly ui = $derived(createUI(this.language));
    private index = $state.raw<Rules>();
    private readonly localized = $derived(
        this.index && localizeRules(this.index, this.language, this.filters.minecraftFilter)
    );
    status = $state<"idle" | "loading" | "ready" | "failed">("idle");
    projectName = (repo: string) => this.initial.repositories[repo]?.name ?? repo;
    readonly query = $derived(filterParams(this.filters).toString());
    readonly activeCount = $derived.by(() => {
        let count = 0;
        for (const kind of filterKinds) {
            const key = `${kind}Filter` as const;
            count += this.filters[key].length;
        }
        if (this.filters.descriptionFilter) {
            count++;
        }
        if (searchTerms(this.filters.nameFilter).length) {
            count++;
        }
        if (this.filters.ruleId) {
            count++;
        }
        return count;
    });

    private readonly results = $derived.by(() => {
        if (!this.query) {
            return null;
        }
        const rules = this.localized ?? (this.initial.sharedId ? this.initial.rules : null);
        return rules && filterRules(rules, this.filters, this.projectName);
    });

    get facets() {
        return this.results ?? this.initial;
    }

    private readonly cards = $derived.by(() => {
        const matches = this.results?.rules ?? this.localized;
        return matches && foldRules(matches, this.projectName, this.filters.minecraftFilter);
    });

    get total() {
        return this.cards?.length ?? this.initial.total;
    }

    readonly pages = $derived(Math.max(1, Math.ceil(this.total / this.perPage)));
    readonly start = $derived((this.currentPage - 1) * this.perPage);
    readonly visible = $derived.by(() => {
        // Preserve the prerendered cards and open details while search loads.
        if (!this.localized) {
            return this.initial.rules;
        }
        const originalPage = this.currentPage === this.initial.number && this.perPage === pageSize;
        const unfiltered = !this.initial.sharedId && !this.query && this.language === "en_US";
        if (originalPage && unfiltered) {
            return this.initial.rules;
        }
        return this.cards!.slice(this.start, this.start + this.perPage);
    });

    loadLanguage() {
        this.language = browserLanguage(this.initial.languages.map((lang) => lang.code));
    }

    setLanguage(value: string) {
        this.language = this.initial.languages.some((lang) => lang.code === value) ? value : "en_US";
        saveLanguage(this.language);
    }

    async load(signal: AbortSignal) {
        if (this.status === "loading" || this.status === "ready") {
            return;
        }
        this.status = "loading";
        try {
            const response = await fetch("/rules.json?v=" + this.initial.revision, { signal });
            if (!response.ok) {
                throw new Error("Cannot load rules");
            }
            const rules = unpackRules(await response.json());
            if (rules.length !== this.initial.indexSize) {
                throw new Error("Mismatched rule index");
            }
            this.index = rules;
            this.status = "ready";
            if (!this.initial.sharedId && this.filters.ruleId && this.visible.length === 1) {
                trackRule("shared", this.visible[0]);
            }
        } catch {
            if (!signal.aborted) {
                this.perPage = pageSize;
                this.status = "failed";
                track("catalog/load-error");
            }
        }
    }

    toggle(kind: (typeof filterKinds)[number], value: string) {
        const key = `${kind}Filter` as const;
        const selected = this.filters[key];
        if (selected.includes(value)) {
            this.filters[key] = selected.filter((item) => item !== value);
        } else {
            this.filters[key] = [...selected, value];
            track("filter/" + kind, { value });
        }
    }

    filterByProject(name: string) {
        const selected = this.filters.projectFilter;
        this.filters.ruleId = "";
        this.filters.projectFilter = selected.length === 1 && selected[0] === name ? [] : [name];
        if (this.filters.projectFilter.length) {
            track("filter/project", { value: name });
        }
    }

    reset() {
        this.filters = emptyFilters();
        this.categoryQuery = "";
        this.projectQuery = "";
        this.typeQuery = "";
    }
}
