import { error } from "@sveltejs/kit";
import { parsePageNumber } from "#lib/catalog.js";
import { browsePage, pageCount } from "#lib/server/catalog.js";
import type { EntryGenerator, PageServerLoad } from "./$types";

export const entries: EntryGenerator = () =>
    Array.from({ length: pageCount - 1 }, (_, i) => ({ number: String(i + 2) }));

export const load: PageServerLoad = ({ params }) => {
    const number = parsePageNumber(params.number, pageCount);
    if (number === null || number === 1) {
        error(404, "Page not found");
    }
    return browsePage(number);
};
