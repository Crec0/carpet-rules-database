import { sveltekit } from "@sveltejs/kit/vite";
import adapter from "@sveltejs/adapter-static";
import { vitePreprocess } from "@sveltejs/vite-plugin-svelte";
import { defineConfig } from "vite";
import { buildInfo } from "./src/lib/server/build-info.ts";
import { validateSite } from "./src/lib/server/site-config.ts";
import { site } from "./src/lib/site.ts";

validateSite(site);

export default defineConfig({
    define: { __BUILD_INFO__: JSON.stringify(buildInfo()) },
    // Static builds write thousands of HTML files and share images alongside src.
    server: { watch: { ignored: ["**/build/**"] } },
    plugins: [
        sveltekit({
            adapter: adapter(),
            // GitHub Pages serves 404.html at arbitrary directory depths.
            paths: { relative: false },
            prerender: { concurrency: 4 },
            preprocess: vitePreprocess()
        })
    ]
});
