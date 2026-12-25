import { browsePage, ruleEntries, sharedRule } from "#lib/server/catalog.js";
import type { PageServerLoad } from "./$types";

export const entries = ruleEntries;
export const load: PageServerLoad = ({ params }) => {
    const { rule, preview } = sharedRule(params.id);
    return { ...browsePage(1, rule), sharedTitle: preview.title };
};
