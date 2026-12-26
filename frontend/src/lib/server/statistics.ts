import { supportedVersions, versionRanges, type RuleCard } from "../catalog";

const order = new Intl.Collator("en", { numeric: true });
function choices(values: Set<string>) {
    const list = [...values];
    const numeric = list.every((value) => value.trim() && Number.isFinite(Number(value)));
    if (numeric) {
        return list.sort((a, b) => Number(a) - Number(b));
    }
    return list.sort(order.compare);
}

// Equivalent decimal spellings (1 and 1.0) describe one numeric choice.
function optionLabel(type: string, value: string) {
    if (type !== "float" && type !== "double") {
        return value;
    }
    if (!value.trim()) {
        return value;
    }

    const number = Number(value);
    if (!Number.isFinite(number)) {
        return value;
    }
    return Object.is(number, -0) ? "-0" : String(number);
}

// Count each project/name once per game, even when two definitions overlap.
// Option metadata belongs to a definition and can differ between versions.
export function statistics(cards: RuleCard[], projectName: (repo: string) => string, versions: string[]) {
    const projects = new Map<string, { name: string; count: number; games: Record<string, number> }>();
    const games: Record<string, number> = {};
    const names = new Map<string, string[]>();
    const folded: { name: string; project: string; count: number }[] = [];
    const types = new Map<string, { required: Set<string>; suggested: Set<string>; missing: number }>();
    const missing: { id: string; name: string; project: string; type: string; games: string }[] = [];
    let definitions = 0;
    for (const card of cards) {
        const project = projectName(card.repo);
        const row = projects.get(project) ?? { name: project, count: 0, games: {} as Record<string, number> };
        row.count++;
        projects.set(project, row);
        const owners = names.get(card.name) ?? [];
        owners.push(project);
        names.set(card.name, owners);
        const variants = [card, ...(card.variants ?? [])];
        if (variants.length > 1) {
            folded.push({ name: card.name, project, count: variants.length });
        }
        definitions += variants.length;
        const supported = new Set<string>();
        for (const rule of variants) {
            const compatible = supportedVersions(rule);
            for (const version of compatible) {
                supported.add(version);
            }
            const { type } = rule;
            const counts = types.get(type) ?? {
                required: new Set<string>(),
                suggested: new Set<string>(),
                missing: 0
            };
            if (rule.options?.length) {
                const choices = rule.strict ? counts.required : counts.suggested;
                for (const option of rule.options) {
                    choices.add(optionLabel(type, option));
                }
            } else {
                counts.missing++;
                missing.push({
                    id: rule.id,
                    name: rule.name,
                    project,
                    type,
                    games: versionRanges(compatible, versions)
                });
            }
            types.set(type, counts);
        }
        for (const game of supported) {
            row.games[game] = (row.games[game] ?? 0) + 1;
            games[game] = (games[game] ?? 0) + 1;
        }
    }
    const duplicates = [];
    for (const [name, owners] of names) {
        if (owners.length > 1) {
            duplicates.push({ name, owners });
        }
    }
    duplicates.sort((a, b) => b.owners.length - a.owners.length || order.compare(a.name, b.name));
    folded.sort(
        (a, b) => b.count - a.count || order.compare(a.name, b.name) || order.compare(a.project, b.project)
    );
    const projectRows = [...projects.values()];
    projectRows.sort((a, b) => b.count - a.count || a.name.localeCompare(b.name));

    const typeRows = Array.from(types, ([type, row]) => ({
        type,
        required: choices(row.required),
        suggested: choices(row.suggested),
        missing: row.missing
    }));
    function total(row: (typeof typeRows)[number]) {
        return row.required.length + row.suggested.length + row.missing;
    }
    typeRows.sort((a, b) => total(b) - total(a) || a.type.localeCompare(b.type));

    return {
        total: cards.length,
        definitions,
        games,
        folded,
        duplicates,
        missing,
        projects: projectRows,
        types: typeRows
    };
}
