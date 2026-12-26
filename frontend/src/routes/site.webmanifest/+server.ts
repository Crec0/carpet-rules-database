import { site } from "#lib/site.js";

export const prerender = true;

export function GET() {
    const manifest = {
        name: site.name,
        short_name: site.shortName,
        icons: [
            { src: "/android-chrome-192x192.png", sizes: "192x192", type: "image/png" },
            { src: "/android-chrome-512x512.png", sizes: "512x512", type: "image/png" }
        ],
        theme_color: "#ffffff",
        background_color: "#ffffff",
        display: "standalone"
    };
    return Response.json(manifest, { headers: { "content-type": "application/manifest+json" } });
}
