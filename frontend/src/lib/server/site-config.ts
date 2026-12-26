import * as v from "valibot";

const text = v.pipe(v.string(), v.nonEmpty(), v.check((value) => value === value.trim()));
const size = v.pipe(v.number(), v.integer(), v.minValue(1));
const config = v.strictObject({
    name: text,
    shortName: text,
    domain: v.pipe(text, v.regex(/^(?:[a-z0-9](?:[a-z0-9-]*[a-z0-9])?\.)+[a-z]{2,}$/)),
    repository: v.pipe(text, v.regex(/^[\w.-]+\/[\w.-]+$/)),
    branch: text,
    pageSize: size,
    pageSizes: v.pipe(v.array(size), v.check((sizes) => new Set(sizes).size === sizes.length)),
    umami: v.variant("enabled", [
        v.strictObject({
            enabled: v.literal(true),
            scriptUrl: v.pipe(text, v.url(), v.startsWith("https://")),
            websiteId: text
        }),
        v.strictObject({
            enabled: v.literal(false),
            scriptUrl: v.string(),
            websiteId: v.string()
        })
    ])
});

export function validateSite(input: unknown) {
    const result = v.safeParse(config, input);
    if (!result.success) {
        const issue = result.issues[0];
        throw new Error("data/site.json " + (v.getDotPath(issue) ?? "") + " " + issue.message);
    }
    if (!result.output.pageSizes.includes(result.output.pageSize)) {
        throw new Error("data/site.json pageSizes must include pageSize");
    }
}
