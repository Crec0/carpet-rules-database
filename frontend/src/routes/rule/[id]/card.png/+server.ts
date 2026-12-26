import { ruleEntries, sharedRule } from "#lib/server/catalog.js";
import { createHash } from "node:crypto";
import { existsSync, mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import type { RequestHandler } from "./$types";

export const prerender = true;
export const entries = ruleEntries;

// Actions scopes the cache to the renderer, fonts and logo. A rule ID can
// stay the same while its release count and compatible versions change.
const cache = process.env.RULE_PREVIEW_CACHE;
if (cache) {
    mkdirSync(cache, { recursive: true });
}

async function imageFor(preview: ReturnType<typeof sharedRule>["preview"]) {
    let path: string | undefined;
    if (cache) {
        const hash = createHash("sha256").update(JSON.stringify(preview));
        path = join(cache, hash.digest("hex") + ".png");
        if (existsSync(path)) {
            return readFileSync(path);
        }
    }

    // Avoid loading the native canvas and fonts on cache hits.
    const { previewImage } = await import("#lib/server/preview-image.js");
    const image = await previewImage(preview);
    if (path) {
        writeFileSync(path, image);
    }
    return image;
}

export const GET: RequestHandler = async ({ params }) => {
    const { preview } = sharedRule(params.id);
    return new Response(await imageFor(preview), { headers: { "content-type": "image/png" } });
};
