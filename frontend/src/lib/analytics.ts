import { site } from "./site";
import type { Rule } from "./types";

type Properties = Record<string, string | number | boolean>;
let tracker: Promise<Umami | undefined> | undefined;

export function startAnalytics() {
    const { umami } = site;
    if (!umami.enabled || tracker || location.hostname !== site.domain || navigator.doNotTrack === "1") {
        return;
    }
    tracker = new Promise((resolve) => {
        const script = document.createElement("script");
        script.src = umami.scriptUrl;
        script.dataset.websiteId = umami.websiteId;
        // Updating the filters rewrites the URL on every keystroke.
        script.dataset.autoTrack = "false";
        script.dataset.excludeSearch = "true";
        script.dataset.excludeHash = "true";
        script.referrerPolicy = "no-referrer";
        script.onload = () => resolve(window.umami);
        script.onerror = () => resolve(undefined);
        document.head.append(script);
    });
    track();
}

export function track(name?: string, data?: Properties) {
    if (!tracker) {
        return;
    }
    const url = location.pathname;
    const referrer = document.referrer ? new URL(document.referrer).origin : "";
    // Queue early actions until the script loads. A blocked tracker must never interrupt browsing.
    void tracker
        .then((client) =>
            client?.track((defaults) => ({
                ...defaults,
                url,
                referrer,
                ...(name && { name, data })
            }))
        )
        .catch(() => {});
}

export function trackRule(action: "copy" | "shared" | "releases" | "source", rule: Rule) {
    track("rule/" + action, { rule: rule.name, project: rule.repo });
}

export function trackLink(link: HTMLAnchorElement, rule: Rule, publication: boolean) {
    track(publication ? "link/publication" : "link/source", {
        provider: link.hostname.replace(/^www\./, ""),
        project: rule.repo,
        rule: rule.name
    });
}
