import { expect, test } from "bun:test";
import { readFileSync } from "node:fs";
import { readProjects } from "../src/lib/projects.ts";
import { identifyRules } from "../src/lib/server/rule-ids.ts";
import { applyOptions } from "../src/lib/server/rule-options.ts";
import { statistics } from "../src/lib/server/statistics.ts";
import { lastAddition } from "../src/lib/server/build-info.ts";
import { relativeTime, localTime } from "../src/lib/publication-time.ts";
import { createUI, dictionaries, preferredLanguage } from "../src/lib/i18n/index.ts";
import {
    availableLanguages,
    foldRules,
    localizeRules,
    parsePageNumber,
    prepareRules,
    packRules,
    unpackRules,
    publicationFor,
    releasesByMinecraft,
    supportedVersions,
    versionRanges
} from "../src/lib/catalog.ts";
import { filterParams, filterRules, matchingLabels, readFilters } from "../src/lib/filters.ts";
import { rulePath, rulePreview } from "../src/lib/share.ts";
import { site } from "../src/lib/site.ts";
import { validateSite } from "../src/lib/server/site-config.ts";

const report = JSON.parse(readFileSync(new URL("../../data/versions.json", import.meta.url), "utf8"));
const rawRules = JSON.parse(readFileSync(new URL("../../data/parsed_data.json", import.meta.url), "utf8"));
const rules = prepareRules(identifyRules(rawRules));
const projects = readProjects(readFileSync(new URL("../../data/repos.toml", import.meta.url), "utf8"));
const projectName = (repo) => projects.get(repo)?.name ?? repo;
const empty = readFilters(new URLSearchParams(), projectName);

test("site settings reject invalid hosts, missing page sizes and incomplete analytics", () => {
    const disabled = { enabled: false, scriptUrl: "", websiteId: "" };
    validateSite({ ...site, umami: disabled });
    expect(() => validateSite({ ...site, domain: "https://example.org/path" })).toThrow("domain");
    expect(() => validateSite({ ...site, pageSizes: [] })).toThrow("pageSize");
    expect(() => validateSite({ ...site, umami: { ...disabled, enabled: true } })).toThrow("umami");
});

test("each language displays the configured site name and home label", () => {
    for (const code of Object.keys(dictionaries)) {
        const { m } = createUI(code);
        expect(m.title).toBe(site.name);
        expect(m.home).toContain(site.shortName);
        expect(m.aboutIntro).toContain(site.name);
    }
});

test("last rule addition ignores edits, removals and new variants of the same project rule", () => {
    const first = { repo: "A", name: "rule" };
    const second = { repo: "B", name: "rule" };
    const history = ["new 2026-03-03", "added 2026-02-02", "first 2026-01-01"];
    const snapshots = {
        new: [second, { ...second, value: "updated" }],
        added: [first, second],
        first: [first]
    };
    const read = (sha) => JSON.stringify(snapshots[sha]);
    expect(lastAddition(history, read, false)).toBe("2026-02-02");
    expect(lastAddition(history.slice(0, 2), read, true)).toBe("");
    expect(lastAddition(history.slice(2), read, false)).toBe("2026-01-01");
});

test("the shared data directory contains a valid website options file that preserves links", () => {
    const text = readFileSync(new URL("../../data/rule-options.toml", import.meta.url), "utf8");
    const configured = applyOptions(rules, text, Object.fromEntries(projects));
    expect(configured.map((rule) => rule.id)).toEqual(rules.map((rule) => rule.id));
    for (const [i, rule] of rules.entries()) {
        if (rule.options?.length) {
            expect(configured[i].options).toBe(rule.options);
            expect(configured[i].strict).toBe(rule.strict);
        }
    }
});

test("fold only by project display name and rule name, picking the highest matching game", () => {
    const sample = {
        ...rules[0],
        name: "demo",
        repo: "a",
        id: "old",
        type: "int",
        options: ["2"],
        value: "2",
        releases: [{ minecraft: ["1.21.9", "1.19"], published: "2026-02-01" }]
    };
    const current = {
        ...sample,
        id: "new",
        repo: "b",
        type: "String",
        value: "on",
        options: null,
        description: "new description",
        releases: [{ minecraft: ["1.21.10", "1.18"], published: "2025-01-01" }]
    };
    const third = { ...sample, id: "another", repo: "c" };
    const names = (repo) => (repo === "c" ? "Other" : "Same");
    const list = [sample, third, current];
    const cards = foldRules(list, names);
    expect(cards.map((card) => card.id)).toEqual(["new", "another"]);
    expect(cards[0].variants).toEqual([sample]);
    expect(foldRules([sample, current], names, ["1.18", "1.19"])[0].id).toBe("old");
    const filters = { ...empty, minecraftFilter: ["1.21.10"] };
    const matches = filterRules(list, filters, names).rules;
    expect(foldRules(matches, names, filters.minecraftFilter)).toEqual([current]);
    expect(foldRules(filterRules(list, { ...empty, ruleId: "old" }, names).rules, names)).toEqual([sample]);
    expect(list[0]).not.toHaveProperty("variants");
});

test("folding before pagination preserves every matching definition and its share link", () => {
    const cards = foldRules(rules, projectName);
    expect(new Set(cards.map((card) => JSON.stringify([projectName(card.repo), card.name]))).size).toBe(
        cards.length
    );
    expect(
        cards.flatMap((card) => [card.id, ...(card.variants ?? []).map((rule) => rule.id)]).sort()
    ).toEqual(rules.map((rule) => rule.id).sort());
    const { versions } = filterRules(rules, empty, projectName);
    for (const card of cards) {
        if (!card.variants) {
            continue;
        }
        const first = versions.find((game) =>
            [card, ...card.variants].some((item) => supportedVersions(item).includes(game))
        );
        if (first) {
            expect(supportedVersions(card)).toContain(first);
        }
    }
});

test("website options respect scope, exclusions, rule specificity and parsed values", () => {
    const definitions = { a: { name: "First" }, b: { name: "Second" }, c: { name: "Third" } };
    const sample = Object.keys(definitions).map((repo) => ({
        ...rules[0],
        name: "demo",
        type: "Level",
        repo,
        options: []
    }));
    const config = '[[options]]\ntype="Level"\nsuggested=["ops","true"]\n';
    const scopes = (extra) =>
        applyOptions(sample, config + extra, definitions).map((item) => item.options.length);
    expect(scopes("")).toEqual([2, 2, 2]);
    expect(scopes('whitelist=["First","b"]')).toEqual([2, 2, 0]);
    expect(scopes('blacklist=["Second"]')).toEqual([2, 0, 2]);
    expect(scopes('whitelist=["a","b"]\nblacklist=["First"]')).toEqual([0, 2, 0]);
    expect(scopes("whitelist=[]")).toEqual([0, 0, 0]);
    const custom = config + '[[options]]\ntype="Level"\nname="demo"\nrequired=["yes"]\nwhitelist=["a"]';
    const known = { ...sample[0], options: ["original"] };
    const result = applyOptions([...sample, known], custom, definitions);
    expect(result[0]).toMatchObject({ options: ["yes"], strict: true, id: sample[0].id });
    expect(result[1]).toMatchObject({ options: ["ops", "true"], strict: false });
    expect(result[3]).toBe(known);
    for (const bad of ['required=["other"]', 'blacklist=["unknown"]', 'whiteList=["a"]']) {
        expect(() => scopes(bad)).toThrow();
    }
    for (const bad of ["", "required=[]", "required=[true]", 'required=["a","a"]']) {
        expect(() => applyOptions(sample, '[[options]]\ntype="Level"\n' + bad, definitions)).toThrow();
    }
});

test("manual defaults override parsed values independently of option fallbacks", () => {
    const rule = { ...rules[0], name: "demo", repo: "a", type: "Level", value: "ops", options: ["ops", "0"] };
    const config = `
        [[options]]
        type = "Level"
        suggested = ["ops", "0"]

        [[options]]
        type = "Level"
        name = "demo"
        whitelist = ["a"]
        default = "0"
    `;
    const projects = { a: { name: "First" }, b: { name: "Second" } };
    const other = { ...rule, repo: "b" };
    const sample = [rule, { ...rule, options: [], value: null }, other];
    const result = applyOptions(sample, config, projects);
    expect(result[0]).toEqual({ ...rule, value: "0" });
    expect(rulePreview(result[0], "First", []).details).toContainEqual(["Default", "0"]);
    expect(result[1]).toMatchObject({ value: "0", options: ["ops", "0"], strict: false });
    expect(result[2]).toBe(other);
    const blank = config.replace('default = "0"', 'default = ""');
    expect(applyOptions([rule], blank, projects)[0].value).toBe("");
    const combined = config + 'required = ["0", "ops"]';
    expect(applyOptions(sample, combined, projects)[1]).toMatchObject({
        value: "0",
        options: ["0", "ops"],
        strict: true
    });
    expect(() => applyOptions(sample, config.replace('default = "0"', "default = 0"), projects)).toThrow();
});

test("category fallbacks match complete normalized categories and preserve known choices", () => {
    const config = `
        [[options]]
        type = "String"
        suggested = ["general"]
        [[options]]
        type = "String"
        category = "command"
        required = ["true", "false", "ops", "0", "1", "2", "3", "4"]
        [[options]]
        type = "String"
        name = "special"
        suggested = ["custom"]
    `;
    const command = {
        ...rules[0],
        type: "String",
        categories: ["feature", "other, CoMmAnD "],
        options: null,
        strict: false
    };
    const known = { ...command, options: ["extreme", "sensible", "off"] };
    const otherType = { ...command, type: "int" };
    const result = applyOptions(
        [
            command,
            known,
            otherType,
            { ...command, categories: ["commands"] },
            { ...command, categories: null },
            { ...command, name: "special" }
        ],
        config,
        {}
    );
    expect(result[0]).toMatchObject({
        strict: true,
        options: ["true", "false", "ops", "0", "1", "2", "3", "4"]
    });
    expect(result[1]).toBe(known);
    expect(result[2]).toBe(otherType);
    expect(result.slice(3).map((rule) => rule.options)).toEqual([["general"], ["general"], ["custom"]]);
    expect(() => applyOptions([], config.replace('"command"', '"  "'), {})).toThrow();
});

test("statistics distinguish project rules, variants and duplicate names", () => {
    const rule = {
        ...rules[0],
        repo: "A",
        type: "int",
        options: ["1"],
        strict: true,
        releases: [{ minecraft: ["1.21"] }]
    };
    const older = { ...rule, strict: false, releases: [{ minecraft: ["1.20", "1.21"] }] };
    const other = { ...rule, repo: "B", options: null, releases: [], source: { minecraft: ["1.20"] } };
    const cards = foldRules([rule, older, other], (repo) => repo);
    const stats = statistics(cards, (repo) => repo, ["1.21", "1.20"]);
    expect(stats.total).toBe(2);
    expect(stats.definitions).toBe(3);
    expect(stats.games).toEqual({ 1.21: 1, "1.20": 2 });
    expect(stats.projects[0].games).toEqual({ 1.21: 1, "1.20": 1 });
    expect(stats.duplicates[0].owners).toEqual(["A", "B"]);
    expect(stats.folded[0].count).toBe(2);
    expect(stats.types).toEqual([{ type: "int", required: ["1"], suggested: ["1"], missing: 0 }]);
    expect(stats.missing).toEqual([]);
});

test("both duplicate lists put the highest counts first and break ties by name", () => {
    const group = (name, repo, count = 1) =>
        Array.from({ length: count }, () => ({ ...rules[0], name, repo }));
    const sample = [
        ...group("beta", "A", 2),
        ...group("beta", "B"),
        ...group("alpha", "A", 2),
        ...group("alpha", "B"),
        ...group("gamma", "A", 4),
        ...group("gamma", "B"),
        ...group("gamma", "C")
    ];
    const { duplicates, folded } = statistics(
        foldRules(sample, (repo) => repo),
        (repo) => repo,
        []
    );
    expect(duplicates.map((row) => [row.name, row.owners.length])).toEqual([
        ["gamma", 3],
        ["alpha", 2],
        ["beta", 2]
    ]);
    expect(folded.map((row) => [row.name, row.count])).toEqual([
        ["gamma", 4],
        ["alpha", 2],
        ["beta", 2]
    ]);
});

test("options count values on a definition, without multiplying by supported games or releases", () => {
    const rule = {
        ...rules[0],
        name: "blueSkullController",
        type: "blueSkullProbability",
        strict: true,
        options: ["vanilla", "surely", "never"],
        releases: [{ minecraft: ["1.21", "1.20"] }, { minecraft: ["1.19"] }]
    };
    const fallback = { ...rule, name: "old", options: [] };
    const configured = applyOptions(
        [rule, fallback],
        '[[options]]\ntype="blueSkullProbability"\nsuggested=["vanilla","never"]',
        {}
    );
    const stats = statistics(foldRules(configured, projectName), projectName, []);
    expect(stats.types).toEqual([
        {
            type: rule.type,
            required: ["never", "surely", "vanilla"],
            suggested: ["never", "vanilla"],
            missing: 0
        }
    ]);
    expect(statistics([rule], projectName, []).types[0]).toEqual({
        type: rule.type,
        required: ["never", "surely", "vanilla"],
        suggested: [],
        missing: 0
    });
});

test("option counts deduplicate each type and column across projects and variants", () => {
    const rule = {
        ...rules[0],
        name: "test",
        repo: "A",
        type: "boolean",
        options: ["true", "false"],
        strict: true
    };
    const list = [
        rule,
        { ...rule, repo: "B" },
        { ...rule, options: ["false", "true"] },
        { ...rule, strict: false },
        { ...rule, strict: false, options: ["false"] },
        { ...rule, type: "String", options: ["true"] },
        { ...rule, options: null },
        { ...rule, options: [] }
    ];
    const stats = statistics(foldRules(list, projectName), projectName, []);
    expect(stats.types).toEqual([
        { type: "boolean", required: ["false", "true"], suggested: ["false", "true"], missing: 0 },
        { type: "String", required: ["true"], suggested: [], missing: 0 }
    ]);
    expect(stats.missing).toEqual([]);
});

test("missing options exclude Java primitives and String but include custom types", () => {
    const types = ["boolean", "byte", "short", "int", "long", "float", "double", "char", "String", "Mode"];
    const cards = types.map((type) => ({ ...rules[0], name: type, type, options: [] }));
    const stats = statistics(cards, projectName, []);
    expect(stats.missing.map((row) => row.type)).toEqual(["Mode"]);
    expect(stats.types.reduce((sum, row) => sum + row.missing, 0)).toBe(1);
    expect(stats.total).toBe(types.length);
});

test("promoted float choices and defaults use short labels without rounding genuine doubles", () => {
    const widened = String(Math.fround(0.05));
    const original = {
        ...rules[0],
        type: "double",
        value: widened,
        strict: false,
        options: [widened, "0.05", String(Math.fround(-0.1)), String(Math.PI), "1.0000000000000002"]
    };
    const [rule] = prepareRules([original]);
    expect(rule.value).toBe("0.05");
    expect(rule.options).toEqual(["0.05", "-0.1", String(Math.PI), "1.0000000000000002"]);
    expect(rule.id).toBe(original.id);
    expect(original.value).toBe(widened);
    expect(prepareRules([{ ...original, type: "String" }])[0].options).toEqual(original.options);
    expect(rulePreview(rule, "Example", []).details.flat().join(" ")).not.toContain(widened);
    for (const n of [0.05, 0.1, -0.1, 0.00000123, 0.33333333, 1.2345678, 1e-40]) {
        const value = Math.fround(n);
        const label = prepareRules([{ ...original, type: "float", value: String(value) }])[0].value;
        expect(Math.fround(Number(label))).toBe(value);
    }
});

test("statistics merge equivalent floating-point choices but preserve different string literals", () => {
    const sample = { ...rules[0], strict: false, options: ["1", "1.0", "0.000833", "8.33E-4"] };
    const stats = statistics(
        [
            { ...sample, type: "double" },
            { ...sample, type: "String" }
        ],
        projectName,
        []
    );
    expect(stats.types.find((row) => row.type === "double").suggested).toEqual(["0.000833", "1"]);
    expect(stats.types.find((row) => row.type === "String").suggested).toHaveLength(4);
});

test("shared cards have unique static paths and keep multiple selected versions", () => {
    const paths = new Set(rules.map((rule) => rulePath(rule.id)));
    expect(paths.size).toBe(rules.length);
    const params = new URLSearchParams("rule=old&minecraft=1.21&minecraft=1.20");
    expect(rulePath("abc", params)).toBe("/rule/abc/?minecraft=1.21&minecraft=1.20");
    expect(params.get("rule")).toBe("old");
    expect(rulePath("abc")).toBe("/rule/abc/");
});

test("chat preview includes card details and preserves gaps in supported versions", () => {
    const rule = {
        name: "example",
        description: 'Set "a" < 2',
        extras: ["Extra note"],
        validators: ["Positive only"],
        categories: ["SURVIVAL"],
        type: "int",
        options: ["1", "2"],
        value: 1,
        strict: false,
        releases: [{ minecraft: ["1.21", "1.20", "1.18"] }]
    };
    const card = rulePreview(rule, "Test Project", ["1.21", "1.20", "1.19", "1.18"]);
    expect(card.title).toBe("example · Test Project");
    expect(card.brand).toBe(site.shortName);
    expect(card.notes).toEqual([rule.description, "Extra note"]);
    expect(card.details).toEqual([
        ["Type", "int"],
        ["Default", "1"],
        ["Suggested Options", "1, 2"],
        ["Categories", "SURVIVAL"],
        ["Minecraft Versions", "1.21–1.20, 1.18"],
        ["Validators", "Positive only"]
    ]);
    expect(card.publication).toBe("Releases (1)");
    const source = rulePreview(
        { ...rule, value: false, strict: true, source: { minecraft: [] }, releases: [] },
        "Demo",
        []
    );
    expect(source.details).toContainEqual(["Default", "false"]);
    expect(source.details).toContainEqual(["Required Options", "1, 2"]);
    expect(source.publication).toBe("Unpublished Source");
});

test("enum types and required choices survive search indexing and sharing", () => {
    const [rule] = unpackRules(
        packRules(
            identifyRules([
                {
                    ...rawRules[0],
                    type: "ExampleSettings$Mode",
                    strict: true,
                    options: ["off", "fast"],
                    value: "fast"
                }
            ])
        )
    );
    expect(rule.type).toBe("ExampleSettings$Mode");
    const preview = rulePreview(rule, "Demo", []);
    expect(preview.details).toContainEqual(["Type", "Mode"]);
    expect(preview.details).toContainEqual(["Required Options", "off, fast"]);
    const character = rulePreview({ ...rule, type: "char", value: "\0" }, "Demo", []);
    expect(character.details).toContainEqual(["Default", "\\u0000"]);
});

test("page jumps accept only whole page numbers in the current result set", () => {
    expect(parsePageNumber("1", 1)).toBe(1);
    expect(parsePageNumber("25", 25)).toBe(25);
    expect(parsePageNumber("12", 25)).toBe(12);
    for (const value of ["", " ", "0", "-2", "+1", "3.5", "1e1", "7abc", "26", "999999999999999999"]) {
        expect(parsePageNumber(value, 25)).toBeNull();
    }
});

test("every interface translation has the English keys and interpolation parameters", () => {
    const params = (value) => (value.match(/\{\w+\}/g) ?? []).sort();
    const english = dictionaries.en_US;
    for (const messages of new Set(Object.values(dictionaries))) {
        for (const value of Object.values(messages)) {
            expect(value.trim()).not.toBe("");
        }
        if (messages === english) {
            continue;
        }
        expect(Object.keys(messages).sort()).toEqual(Object.keys(english).sort());
        for (const [key, value] of Object.entries(messages)) {
            expect(params(value)).toEqual(params(english[key]));
        }
    }
});

test("language preferences match by region and script with an English fallback", () => {
    const available = Object.keys(dictionaries);
    expect(preferredLanguage(available, ["en-GB"])).toBe("en_GB");
    expect(preferredLanguage(available, ["invalid_", "de", "fr-CA"])).toBe("fr_FR");
    expect(preferredLanguage(["en_US", "fr_12", "fr_FR"], ["fr-CA"])).toBe("fr_FR");
    expect(preferredLanguage(available, ["zh-HK"])).toBe("zh_TW");
    expect(preferredLanguage(available, ["zh-Hans"])).toBe("zh_CN");
    expect(preferredLanguage(available, ["de-DE"])).toBe("en_US");
    expect(createUI("de_DE").m).toEqual(createUI("en_US").m);
});

test("rule counts and release ages use the selected language", () => {
    const ui = createUI("fr_FR");
    expect(ui.count(1)).toBe("1 règle");
    expect(ui.count(2, true)).toBe("Afficher 2 règles");
    expect(ui.count(1234)).toBe(ui.number(1234) + " règles");
    expect(relativeTime(0, 60000, ui.relative, ui.m.now)).toBe("il y a 1 minute");
    expect(relativeTime(0, 1000, ui.relative, ui.m.now)).toBe(ui.m.now);
});

test("release age uses the current clock and the detailed time includes the system time zone", () => {
    const now = Date.parse("2026-06-01T00:00:00Z");
    expect(relativeTime(now - 2000, now)).toBe("just now");
    expect(relativeTime(now - 60000, now)).toBe("1 minute ago");
    expect(relativeTime(now - 7200000, now)).toBe("2 hours ago");
    expect(relativeTime(now - 86400000, now)).toBe("1 day ago");
    expect(relativeTime(now - 28 * 86400000, now)).toBe("4 weeks ago");
    expect(relativeTime(now - 90 * 86400000, now)).toBe("3 months ago");
    expect(relativeTime(now - 365 * 86400000, now)).toBe("1 year ago");
    expect(localTime(now)).toContain(Intl.DateTimeFormat().resolvedOptions().timeZone);
});

test("old boxed links resolve to the corresponding primitive rule", () => {
    const sample = { ...rawRules[0], type: "boolean" };
    const [old] = identifyRules([{ ...sample, type: "Boolean" }]);
    const [current] = identifyRules([sample]);
    expect(current.type).toBe("boolean");
    expect(current.id).not.toBe(old.id);
    expect(filterRules([current], { ...empty, ruleId: old.id }, projectName).rules).toEqual([current]);
});

test("rule IDs are unique and survive new releases, source revisions and reordered input", () => {
    const original = identifyRules(rawRules);
    const updated = rawRules.toReversed().map((rule) => ({
        ...rule,
        releases: rule.releases.map((release) => ({ ...release, version: "next", minecraft: ["26.2"] })),
        ...(rule.source && { source: { ...rule.source, revision: "next" } })
    }));
    expect(identifyRules(updated).map((rule) => rule.id)).toEqual(original.map((rule) => rule.id).reverse());
});

test("an exact shared link isolates a card even within the same project, name and game version", () => {
    const sample = rawRules.find((rule) => rule.releases.length);
    const version = sample.releases[0].minecraft[0];
    const duplicates = identifyRules([
        sample,
        { ...sample, conditions: ["another condition"] },
        { ...sample, repo: "other/demo" }
    ]);
    for (const rule of duplicates) {
        const params = new URLSearchParams({ rule: rule.id, minecraft: version });
        const filters = readFilters(params, projectName);
        expect(filterParams(filters)).toEqual(params);
        expect(filterRules(duplicates, filters, projectName).rules).toEqual([rule]);
    }
    expect(filterRules(duplicates, { ...empty, ruleId: "missing" }, projectName).rules).toEqual([]);
});

test("build and shared URLs normalize mixed-case categories and remove duplicates", () => {
    const [rule] = prepareRules([
        { name: "sample", releases: [], categories: ["BugFix, BUGFIX", "bugfix", " Feature "] }
    ]);
    expect(rule.categories).toEqual(["BUGFIX", "FEATURE"]);
    const filters = readFilters(
        new URLSearchParams("category=bugfix&category=BugFix&category=feature"),
        projectName
    );
    expect(filters.categoryFilter).toEqual(rule.categories);
    expect(filterParams(filters).getAll("category")).toEqual(rule.categories);
    expect(
        rules.every((rule) => rule.categories.every((category) => category === category.toUpperCase()))
    ).toBe(true);
});

test("release links use publication dates, while compatibility merges and sorts exact Minecraft versions", () => {
    const older = {
        url: "a",
        published: "2026-03-01T15:00:00Z",
        version: "2",
        minecraft: ["1.21.10", "1.21.1"]
    };
    const newer = { url: "z", published: "2026-04-01T12:34:56Z", version: "1", minecraft: ["1.20", "1.20"] };
    const [rule] = prepareRules([{ name: "sample", releases: [older, newer] }]);
    expect(publicationFor(rule)).toEqual(newer);
    expect(publicationFor(rule, ["1.21.1"])).toEqual(older);
    expect(publicationFor(rule, ["1.21"])).toBeUndefined();
    expect(supportedVersions(rule)).toEqual(["1.21.10", "1.21.1", "1.20"]);
    expect(supportedVersions(rule, ["1.21.1"])).toEqual(["1.21.1"]);
    expect(supportedVersions({ source: { minecraft: ["1.20", "1.21"] } }, ["1.20"])).toEqual(["1.20"]);
});

test("rule languages preserve identifiers, fall back by field and respect selected games", () => {
    const sample = [
        {
            name: "enabled",
            id: "stable",
            repo: "demo",
            description: "Enabled",
            extras: ["More"],
            validators: ["Positive"],
            releases: [{ minecraft: ["1.21"] }, { minecraft: ["1.20"] }],
            translations: [
                { language: "fr_FR", minecraft: ["1.20"], description: "Ancienne" },
                {
                    language: "fr_FR",
                    minecraft: ["1.21"],
                    name: "Activer",
                    description: "Activé",
                    validators: ["Positif"]
                }
            ]
        }
    ];
    expect(availableLanguages(sample).map((x) => x.code)).toEqual(["en_US", "fr_FR"]);
    const localized = localizeRules(sample, "fr_FR", []);
    expect(localized[0]).toMatchObject({
        name: "enabled",
        id: "stable",
        description: "Activé",
        extras: ["More"],
        validators: ["Positif"]
    });
    for (const nameFilter of ["enabled", "activer", "activé", "positif", "more"]) {
        expect(filterRules(localized, { ...empty, nameFilter }, projectName).rules).toEqual(localized);
    }
    expect(localizeRules(sample, "fr_FR", ["1.20"])[0].description).toBe("Ancienne");
    expect(localizeRules(sample, "de_DE", [])).toEqual(sample);
    expect(localizeRules(sample, "en_US", [])).toBe(sample);
});

test("one search ranks all name matches before descriptions and keeps each card once", () => {
    const sample = [
        { name: "alpha", description: "Turn on air compost here" },
        { name: "betterAirCompost", description: "Air compost" },
        { name: "airCompots" },
        { name: "airCompost" },
        { name: "unrelated" }
    ].map((rule) => ({ ...rule, repo: "A", releases: [] }));
    const { rules } = filterRules(sample, { ...empty, nameFilter: "AIR Com post" }, projectName);
    expect(rules.map((r) => r.name)).toEqual(["airCompost", "betterAirCompost", "airCompots", "alpha"]);
});

test("main search and legacy description links include extras and validator text", () => {
    const rule = {
        name: "sample",
        extras: ["One more note"],
        validators: ["Must be positive"],
        releases: []
    };
    for (const descriptionFilter of ["MORE NOTE", "positive"]) {
        expect(filterRules([rule], { ...empty, nameFilter: descriptionFilter }, projectName).rules).toEqual([
            rule
        ]);
        expect(filterRules([rule], { ...empty, descriptionFilter }, projectName).rules).toEqual([rule]);
    }
});

test("release pages use the newest supported Minecraft version and keep publication links independent", () => {
    const releases = [
        { version: "new backport", minecraft: ["1.21.9"] },
        { version: "older", minecraft: ["1.21.1", "1.21.10", "1.21.2"] },
        { version: "current", minecraft: ["26.1", "26.2"] },
        { version: "unknown", minecraft: [] }
    ];
    const ordered = releasesByMinecraft(releases);
    expect(ordered.map((r) => r.version)).toEqual(["current", "older", "new backport", "unknown"]);
    expect(ordered[1].minecraft).toEqual(["1.21.10", "1.21.2", "1.21.1"]);
    expect(releases[0].version).toBe("new backport");
    expect(releases[1].minecraft[0]).toBe("1.21.1");
});

test("compact Minecraft ranges preserve gaps and order both endpoints and ranges newest first", () => {
    const all = ["26.2", "26.1.1", "26.1", "1.21.11", "1.21.10", "1.21.9", "1.21.8", "1.21.7"];
    expect(versionRanges([], all)).toBe("");
    expect(versionRanges(["1.21.10"], all)).toBe("1.21.10");
    expect(versionRanges(["1.21.10", "1.21.9", "1.21.10", "26.1", "26.1.1", "1.21.7"], all)).toBe(
        "26.1.1–26.1, 1.21.10–1.21.9, 1.21.7"
    );
    expect(versionRanges(all, all)).toBe("26.2–1.21.7");
});

test("compact ranges reproduce each rule's exact supported versions", () => {
    const { versions } = filterRules(rules, empty, projectName);
    for (const rule of rules) {
        const games = supportedVersions(rule);
        const ranges = versionRanges(games, versions);
        const expanded = ranges
            ? ranges.split(", ").flatMap((range) => {
                  const [first, last] = range.split("–");
                  return last ? versions.slice(versions.indexOf(first), versions.indexOf(last) + 1) : [first];
              })
            : [];
        expect(expanded).toEqual(games);
    }
});

test("each declared game links to its publication or source", () => {
    for (const rule of rules) {
        const record = report[rule.repo];
        if (rule.source) {
            expect(rule.source.url).toBe(record.source.url);
        }
        for (const release of rule.releases) {
            for (const game of release.minecraft) {
                expect(publicationFor(rule, [game])?.url).toBe(release.url);
                if (record[game].parsed) {
                    expect(release.url).toBe(record[game].url);
                }
            }
        }
    }
});

test("the search index keeps every rule and publication after deduplication", () => {
    const packed = packRules(rules);
    expect(unpackRules(JSON.parse(JSON.stringify(packed)))).toEqual(rules);
    expect(packed.releases.length).toBeLessThan(rules.flatMap((rule) => rule.releases).length);
});

test("each Minecraft version shows exactly its explicitly supported rules", () => {
    const expected = new Map();
    for (const [index, rule] of rules.entries()) {
        expect(projects.has(rule.repo)).toBe(true);
        const targets = rule.source ? [rule.source] : rule.releases;
        for (const { minecraft } of targets) {
            for (const version of minecraft) {
                if (!expected.has(version)) {
                    expected.set(version, new Set());
                }
                expected.get(version).add(index);
            }
        }
    }
    const { versions } = filterRules(rules, empty, projectName);
    expect(versions.length).toEqual(expected.size);
    for (const version of versions) {
        const {
            rules: actual,
            projects,
            categories,
            versions: choices
        } = filterRules(rules, { ...empty, minecraftFilter: [version] }, projectName);
        expect(actual.length).toBe(expected.get(version).size);
        expect(choices).toEqual(versions);
        expect(new Set(projects)).toEqual(new Set(actual.map((rule) => projectName(rule.repo))));
        expect(new Set(categories)).toEqual(new Set(actual.flatMap((rule) => rule.categories ?? [])));
        let i = 0;
        for (const index of expected.get(version)) {
            expect(actual[i++]).toBe(rules[index]);
        }
    }
    expect(filterRules(rules, empty, projectName).rules).toHaveLength(rules.length);
    expect(filterRules(rules, { ...empty, minecraftFilter: ["missing"] }, projectName).rules).toHaveLength(0);
});

test("project links use the configured repository even with a separate publication provider", () => {
    expect(projects.get("gnembon/fabric-carpet").url).toBe("https://github.com/gnembon/fabric-carpet");
    expect(projects.get("Ma_124/mc-anvil-crush").url).toBe("https://gitlab.com/Ma_124/mc-anvil-crush");
    expect(projects.get("kikugie/stackable-shulkers-fix").url).toBe(
        "https://codeberg.org/kikugie/stackable-shulkers-fix"
    );
});

test("patch releases sort numerically and never match a version prefix", () => {
    const sample = ["1.21.1", "1.21.10", "1.21", "1.21.9"].map((version) => ({
        name: "demo",
        releases: [{ minecraft: [version] }]
    }));
    const result = filterRules(sample, { ...empty, minecraftFilter: ["1.21"] }, projectName);
    expect(result.versions).toEqual(["1.21.10", "1.21.9", "1.21.1", "1.21"]);
    expect(result.rules).toEqual([sample[2]]);
});

test("multiple versions match any selection once and preserve the selection in shared URLs", () => {
    const params = new URLSearchParams("minecraft=1.21&minecraft=1.20&minecraft=1.21&minecraft=");
    const filters = readFilters(params, projectName);
    expect(filters.minecraftFilter).toEqual(["1.21", "1.20"]);
    expect(readFilters(filterParams(filters), projectName)).toEqual(filters);
    const both = { ...sampleRules[0], releases: [{ minecraft: ["1.20", "1.21"] }] };
    const result = filterRules([...sampleRules, both], filters, projectName);
    expect(result.rules).toEqual([...sampleRules.slice(0, 4), both]);
    expect(result.projects).toEqual(["A", "B"]);
    expect(result.categories).toEqual(["blue", "red"]);
    expect(result.versions).toEqual(["1.23", "1.22", "1.21", "1.20"]);
    expect(
        filterRules(sampleRules, { ...filters, projectFilter: ["A"], categoryFilter: ["red"] }, projectName)
            .rules
    ).toEqual([sampleRules[0], sampleRules[3]]);
});

test("cards show only matching versions and order publications by their matching versions", () => {
    const latest = { url: "backport", minecraft: ["26.2", "1.20"] };
    const earlier = { url: "previous", minecraft: ["1.21", "1.21.1", "1.21.2"] };
    const rule = { releases: [latest, earlier, { url: "other", minecraft: ["1.19"] }] };
    const selected = ["1.20", "1.21", "1.21.1", "26.1"];
    expect(supportedVersions(rule, selected)).toEqual(["1.21.1", "1.21", "1.20"]);
    expect(publicationFor(rule, selected)).toBe(latest);
    expect(releasesByMinecraft(rule.releases, selected)).toEqual([
        { url: "previous", minecraft: ["1.21.1", "1.21"] },
        { url: "backport", minecraft: ["1.20"] }
    ]);
    expect(latest.minecraft).toEqual(["26.2", "1.20"]);
});

test("project, category and version work together and links preserve filter choices", () => {
    const params = new URLSearchParams(
        "repo=gnembon/fabric-carpet&category=creative&minecraft=1.21&type=boolean"
    );
    const filters = readFilters(params, projectName);
    expect(filters.descriptionFilter).toBe("");
    expect(filters.projectFilter).toEqual(["Carpet"]);
    const { rules: matches } = filterRules(rules, filters, projectName);
    expect(matches.length).toBeGreaterThan(0);
    for (const rule of matches) {
        expect(rule.repo).toBe("gnembon/fabric-carpet");
        expect(rule.categories).toContain("CREATIVE");
        expect(rule.releases.flatMap((release) => release.minecraft)).toContain("1.21");
    }
    const query = filterParams(filters);
    expect(query.getAll("type")).toEqual(["boolean"]);
    expect(matches.every((rule) => rule.type === "boolean")).toBe(true);
    expect(readFilters(query, projectName)).toEqual(filters);
});

test("strict search matches only complete names, with fuzzy mode as the default", () => {
    const sample = ["airCompost", "airCompost", "airCompostFix", "airCompose", "other", "localized"].map(
        (name, i) => ({
            name,
            repo: String(i),
            type: "int",
            releases: [],
            description: i === 4 ? "airCompost" : "",
            localizedName: i === 5 ? "Autre" : undefined
        })
    );
    const filters = readFilters(new URLSearchParams("name=airCompost"), projectName);
    expect(filters.strictMatch).toBe(false);
    expect(filterRules(sample, filters, projectName).rules).toEqual(sample.slice(0, 5));
    const strict = readFilters(new URLSearchParams("name=AirCompost&strict=1"), projectName);
    expect(filterRules(sample, strict, projectName).rules).toEqual(sample.slice(0, 2));
    expect(readFilters(filterParams(strict), projectName)).toEqual(strict);
    expect(
        filterRules(sample, { ...strict, nameFilter: " air compost | autre " }, projectName).rules
    ).toEqual([sample[0], sample[1], sample[5]]);
    expect(filterParams({ ...strict, nameFilter: "" }).toString()).toBe("");
});

test("rule search ignores whitespace, keeps alternatives and ranks names before partial and fuzzy matches", () => {
    const sample = ["airCompose", "fastAirCompost", "airCompostFix", "airCompost", "somethingElse"].map(
        (name) => ({ name, repo: "A", releases: [] })
    );
    const search = (nameFilter) =>
        filterRules(sample, { ...empty, nameFilter }, projectName).rules.map((r) => r.name);
    expect(search("  AiR  com\tpost | ")).toEqual([
        "airCompost",
        "airCompostFix",
        "fastAirCompost",
        "airCompose"
    ]);
    expect(search("air compost | something else").slice(0, 2)).toEqual(["airCompost", "somethingElse"]);
    expect(search(" |  ")).toEqual(sample.map((rule) => rule.name));
    expect(filterParams({ ...empty, nameFilter: "   " }).toString()).toBe("");
});

test("rule search accepts typos, missing letters and abbreviations in the actual catalog", () => {
    for (const [query, expected] of [
        ["air compots", "airCompost"],
        ["air compst", "airCompost"],
        ["air comppost", "airCompost"],
        ["air cmpst", "airCompost"],
        ["accrte blck", "accurateBlockPlacement"]
    ]) {
        const result = filterRules(rules, { ...empty, nameFilter: query }, projectName);
        expect(result.rules[0]?.name).toBe(expected);
    }
});

test("category search is case-insensitive and clearing it restores all options", () => {
    const labels = ["Creative", "survival", "command"];
    expect(matchingLabels(labels, "  EATi  ")).toEqual(["Creative"]);
    expect(matchingLabels(labels, "")).toEqual(labels);
});

function sampleRule(repo, type, category, game) {
    const minecraft = [game];
    return {
        repo,
        type,
        name: "drop",
        description: "items",
        categories: [category],
        releases: [{ minecraft }]
    };
}

const sampleRules = [
    sampleRule("A", "int", "red", "1.20"),
    sampleRule("B", "String", "red", "1.20"),
    sampleRule("A", "double", "blue", "1.20"),
    { ...sampleRule("A", "int", "red", "1.21"), releases: [], source: { minecraft: ["1.21"] } },
    { ...sampleRule("C", "boolean", "green", "1.22"), name: "other" },
    { ...sampleRule("D", "float", "gray", "1.23"), description: "blocks" }
];

test("type selections round-trip and constrain the other lists while allowing more types", () => {
    const filters = readFilters(new URLSearchParams("type=int&type=double&type=int"), projectName);
    expect(filters.typeFilter).toEqual(["int", "double"]);
    expect(readFilters(filterParams(filters), projectName)).toEqual(filters);
    const result = filterRules(sampleRules, filters, projectName);
    expect(result.rules).toEqual([sampleRules[0], sampleRules[2], sampleRules[3]]);
    expect(result.projects).toEqual(["A"]);
    expect(result.categories).toEqual(["blue", "red"]);
    expect(result.versions).toEqual(["1.21", "1.20"]);
    expect(result.types).toContain("String");
    const narrowed = filterRules(
        sampleRules,
        { ...filters, minecraftFilter: ["1.20"], categoryFilter: ["red"] },
        projectName
    );
    expect(narrowed.types).toEqual(["int", "String"]);
    expect(narrowed.rules).toEqual([sampleRules[0]]);
});

test("each option list respects the other selections and text searches", () => {
    const filters = {
        nameFilter: "DR PO",
        descriptionFilter: "item",
        minecraftFilter: ["1.20"],
        projectFilter: ["A"],
        categoryFilter: ["red"]
    };
    const candidates = [
        ...sampleRules,
        { ...sampleRules[0], name: "unrelated" },
        { ...sampleRules[0], description: "blocks" }
    ];
    const result = filterRules(candidates, filters, projectName);
    expect(result.rules).toEqual([sampleRules[0]]);
    expect(result.projects).toEqual(["A", "B"]);
    expect(result.categories).toEqual(["blue", "red"]);
    expect(result.versions).toEqual(["1.21", "1.20"]);

    const more = filterRules(
        candidates,
        { ...filters, projectFilter: ["A", "B"], categoryFilter: ["red", "blue"] },
        projectName
    );
    expect(more.rules).toEqual(sampleRules.slice(0, 3));
    expect(more.versions).toEqual(["1.21", "1.20"]);
});

test("a conflicting selection leaves valid alternatives available and clearing restores all choices", () => {
    const filters = { ...empty, minecraftFilter: ["1.21"], projectFilter: ["B"] };
    const result = filterRules(sampleRules, filters, projectName);
    expect(result.rules).toEqual([]);
    expect(result.projects).toEqual(["A"]);
    expect(result.versions).toEqual(["1.20"]);
    expect(result.categories).toEqual([]);
    expect(filters.projectFilter).toEqual(["B"]);
    expect(filterRules(sampleRules, { ...filters, nameFilter: "absent" }, projectName)).toEqual({
        rules: [],
        projects: [],
        versions: [],
        categories: [],
        types: []
    });
    const reset = filterRules(sampleRules, empty, projectName);
    expect(reset.projects).toEqual(["A", "B", "C", "D"]);
    expect(reset.categories).toEqual(["blue", "gray", "green", "red"]);
    expect(reset.versions).toEqual(["1.23", "1.22", "1.21", "1.20"]);
});
