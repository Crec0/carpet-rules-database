import { site } from "#lib/site.js";

export const prerender = true;
export const GET = () => new Response(site.domain + "\n");
