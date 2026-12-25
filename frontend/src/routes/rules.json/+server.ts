import { searchIndex } from "#lib/server/catalog.js";

export const prerender = true;
export const GET = () =>
    new Response(searchIndex, {
        headers: { "content-type": "application/json; charset=utf-8" }
    });
