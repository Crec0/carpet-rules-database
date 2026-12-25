import { filterParams, filterRules, readFilters } from "./filters";
import { searchTerms } from "./rule-search";
import { browserLanguage, createUI, saveLanguage } from "./i18n";
import { track, trackRule } from "./analytics";
import { foldRules, localizeRules, pageSize, unpackRules, type BrowsePage } from "./catalog";
import type { Rules } from "./types";

export class AppState {
    constructor(readonly initial: BrowsePage) {
        this.currentPage = initial.number;
        if (initial.sharedId) this.filters.ruleId = initial.sharedId;
    }

    filters = $state(readFilters(new URLSearchParams(), (repo) => repo));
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
    readonly activeCount = $derived(
        this.filters.categoryFilter.length +
            this.filters.projectFilter.length +
            this.filters.minecraftFilter.length +
            this.filters.typeFilter.length +
            Number(!!this.filters.descriptionFilter) +
            Number(searchTerms(this.filters.nameFilter).length > 0) +
            Number(!!this.filters.ruleId)
    );
    private readonly results = $derived.by(() => {
        if (!this.query) return null;
        const rules = this.localized ?? (this.initial.sharedId ? this.initial.rules : null);
        return rules && filterRules(rules, this.filters, this.projectName);
    });
    get versions() {
        return this.results?.versions ?? this.initial.versions;
    }
    get projects() {
        return this.results?.projects ?? this.initial.projects;
    }
    get categories() {
        return this.results?.categories ?? this.initial.categories;
    }
    get types() {
        return this.results?.types ?? this.initial.types;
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
        if (
            !this.localized ||
            (!this.initial.sharedId &&
                this.language === "en_US" &&
                !this.query &&
                this.perPage === pageSize &&
                this.currentPage === this.initial.number)
        ) {
            return this.initial.rules;
        }
        return this.cards!.slice(this.start, this.start + this.perPage);
    });

    get indexUrl() {
        return "/rules.json?v=" + this.initial.revision;
    }

    loadLanguage() {
        this.language = browserLanguage(this.initial.languages.map((lang) => lang.code));
    }

    setLanguage(value: string) {
        this.language = this.initial.languages.some((lang) => lang.code === value) ? value : "en_US";
        saveLanguage(this.language);
    }

    async load(signal: AbortSignal) {
        if (this.status === "loading" || this.status === "ready") return;
        this.status = "loading";
        try {
            const response = await fetch(this.indexUrl, { signal });
            if (!response.ok) throw new Error("Cannot load rules");
            const rules = unpackRules(await response.json());
            if (rules.length !== this.initial.indexSize) throw new Error("Mismatched rule index");
            this.index = rules;
            this.status = "ready";
            if (!this.initial.sharedId && this.filters.ruleId && this.visible.length === 1)
                trackRule("shared", this.visible[0]);
        } catch {
            if (!signal.aborted) {
                this.status = "failed";
                track("catalog/load-error");
            }
        }
    }

    toggle(kind: "category" | "project" | "minecraft" | "type", value: string) {
        const key = `${kind}Filter` as const;
        const selected = this.filters[key];
        this.filters[key] = selected.includes(value)
            ? selected.filter((v) => v !== value)
            : [...selected, value];
        if (!selected.includes(value)) track("filter/" + kind, { value });
    }

    filterByProject(name: string) {
        const selected = this.filters.projectFilter;
        this.filters.ruleId = "";
        this.filters.projectFilter = selected.length === 1 && selected[0] === name ? [] : [name];
        if (this.filters.projectFilter.length) track("filter/project", { value: name });
    }

    reset() {
        this.filters = readFilters(new URLSearchParams(), this.projectName);
        this.categoryQuery = "";
        this.projectQuery = "";
        this.typeQuery = "";
    }
}
