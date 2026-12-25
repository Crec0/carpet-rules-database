import type { Rule } from "./types";

export function searchTerms(query: string) {
    return query.replace(/\s+/g, "").split("|").filter(Boolean);
}

export function descriptionText(rule: Rule) {
    return [rule.description, ...(rule.extras ?? []), ...(rule.validators ?? [])].join("\n").toLowerCase();
}

// Catalog records are immutable. Normalize the longer text only once across keystrokes.
const descriptions = new WeakMap<Rule, string>();

// Minimum edits to match any substring, including swaps of adjacent letters.
// A zero first row lets a match start anywhere in the rule name.
function substringDistance(name: string, term: string, limit: number) {
    let previous = new Array<number>(name.length + 1).fill(0);
    let older = previous.slice();
    let current = previous.slice();
    for (let i = 1; i <= term.length; i++) {
        current[0] = i;
        let best = i;
        for (let j = 1; j <= name.length; j++) {
            let cost = Math.min(
                previous[j] + 1,
                current[j - 1] + 1,
                previous[j - 1] + Number(term[i - 1] !== name[j - 1])
            );
            if (i > 1 && j > 1 && term[i - 1] === name[j - 2] && term[i - 2] === name[j - 1]) {
                cost = Math.min(cost, older[j - 2] + 1);
            }
            current[j] = cost;
            best = Math.min(best, cost);
        }
        if (best > limit || i === term.length) return best;
        [older, previous, current] = [previous, current, older];
    }
    return 0;
}

function rank(name: string, term: string) {
    if (name === term) return 0;
    if (name.startsWith(term)) return 1;
    if (name.includes(term)) return 2;
    // Keep short searches precise and allow up to three mistakes in longer names.
    if (term.length < 4 || (term.length === 4 && name.length > 5)) return Infinity;
    const limit = Math.min(3, Math.max(1, Math.floor(term.length / 5)));
    if (term.length > name.length + limit) return Infinity;
    const distance = substringDistance(name, term, limit);
    if (distance <= limit) return 2 + distance + Math.abs(term.length - name.length) / name.length;

    // Allow abbreviated names such as "aircmpst", but avoid widely scattered letters.
    for (let start = name.indexOf(term[0]); start >= 0; start = name.indexOf(term[0], start + 1)) {
        let end = start;
        for (let i = 1; i < term.length && end >= 0; i++) end = name.indexOf(term[i], end + 1);
        if (end < 0) break;
        if (end - start < term.length * 2) return 6 + (end - start) / term.length;
    }
    return Infinity;
}

export function ruleSearch(query: string, strict = false) {
    const terms = searchTerms(query.toLowerCase());
    if (!terms.length) return null;
    return (rule: Rule) => {
        const name = rule.name.toLowerCase().replace(/\s+/g, "");
        let best = Infinity;
        const localized = rule.localizedName?.toLowerCase().replace(/\s+/g, "");
        if (strict) return terms.includes(name) || (localized && terms.includes(localized)) ? 0 : Infinity;
        for (const term of terms) {
            best = Math.min(best, rank(name, term));
            if (localized) best = Math.min(best, rank(localized, term));
        }
        if (best !== Infinity) return best;

        let text = descriptions.get(rule);
        if (text === undefined) {
            text = descriptionText(rule).replace(/[^\S\n]+/g, "");
            descriptions.set(rule, text);
        }
        return terms.some((term) => text.includes(term)) ? 8 : Infinity;
    };
}
