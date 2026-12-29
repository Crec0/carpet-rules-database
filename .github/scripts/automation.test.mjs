import { expect, test } from "bun:test";
import { changes, deployedChanges, snapshot } from "./rule-changes.mjs";
import { notify, summary } from "./notify.mjs";

const catalog = `
[[carpet-extension]]
display-name = "Sample"
repository = "owner/sample"
jar-publisher = "github"
`;
const rule = {
    name: "one",
    repo: "owner/sample",
    type: "String",
    value: "ops",
    categories: ["command"],
    strict: true,
    options: [],
    extras: [],
    validators: [],
    description: "A command",
    conditions: [],
    releases: [{ minecraft: ["1.20"], url: null, version: "1" }]
};

function catalogReader(list, config = "") {
    const files = {
        "repos.toml": catalog,
        "rule-options.toml": config,
        "parsed_data.json": JSON.stringify(list)
    };
    return (file) => files[file];
}

function rules(list, config) {
    return snapshot(catalogReader(list, config));
}

test("the summary counts one rule per project and name, including release-only changes", () => {
    const older = { ...rule, value: "false" };
    const before = rules([rule, older, { ...rule, name: "removed" }]);
    expect(before.total).toBe(2);
    expect(changes(before, before)).toBe("No rule changes.");
    const release = { minecraft: ["1.21"], url: null, version: "2" };
    const after = rules([{ ...rule, releases: [release] }, older, { ...rule, name: "added" }]);
    expect(changes(before, after)).toBe("Sample => M: 1, A: 1, D: 1");
    expect(deployedChanges(null, after)).toBe("No previous deployment to compare.");
    expect(deployedChanges(catalogReader([rule, older]), after)).toBe("Sample => M: 1, A: 1, D: 0");
    const manual = rules([rule, older], '[[options]]\ntype="String"\ncategory="command"\nrequired=["ops"]');
    expect(changes(rules([rule, older]), manual)).toBe("Sample => M: 1, A: 0, D: 0");
});

test("only changed projects appear, including new and removed projects", () => {
    const removed = { ...rule, repo: "Old" };
    const added = { ...rule, repo: "New" };
    const before = rules([rule, removed]);
    const after = rules([added, rule]);
    expect(changes(before, after)).toBe("New => M: 0, A: 1, D: 0\nOld => M: 0, A: 0, D: 1");
});

const env = {
    GITHUB_SERVER_URL: "https://github.com",
    GITHUB_REPOSITORY: "owner/repo",
    GITHUB_RUN_ID: "42",
    RULE_TOTAL: "23",
    RULE_CHANGES: "Sample => M: 2, A: 1, D: 3",
    BUILD_RESULT: "success",
    DEPLOY_RESULT: "success"
};

test("the summary reports actual deployment and failure states", () => {
    const status = (overrides) => summary({ ...env, ...overrides }).embeds[0].fields[2].value;
    expect(status({})).toBe("Deployed successfully");
    expect(status({ DEPLOY_RESULT: "failure" })).toBe("Deployment failed");
    expect(status({ DEPLOY_RESULT: "cancelled" })).toBe("Deployment cancelled");
    expect(status({ BUILD_RESULT: "failure", DEPLOY_RESULT: "skipped" })).toContain("Deployment not started");
    expect(status({ UPDATE_RESULT: "failure", DEPLOY_RESULT: undefined })).toContain("Update failed");
});

test("Discord is optional and receives one summary with mentions disabled", async () => {
    const sent = [];
    const send = async (_, request) => {
        sent.push(JSON.parse(request.body));
        return { ok: true };
    };
    await notify(env, send);
    expect(sent).toHaveLength(0);
    await notify({ ...env, CARPET_RULES_WEBHOOK_URL: "stub" }, send);
    expect(sent).toHaveLength(1);
    expect(sent[0].allowed_mentions.parse).toEqual([]);
    const embed = sent[0].embeds[0];
    expect(embed.fields.map((field) => field.value)).toEqual([
        "23",
        env.RULE_CHANGES,
        "Deployed successfully"
    ]);
    expect(embed.url).toBe("https://github.com/owner/repo/actions/runs/42");
});

test("Discord keeps each project on one line when the summary spans fields", async () => {
    const lines = Array.from({ length: 55 }, (_, i) => `Project ${i} => M: 120, A: 0, D: 0`);
    let fields;
    await notify(
        { ...env, RULE_CHANGES: lines.join("\n"), CARPET_RULES_WEBHOOK_URL: "stub" },
        (_, request) => {
            fields = JSON.parse(request.body).embeds[0].fields;
            return { ok: true };
        }
    );
    expect(fields.every(({ value }) => value.length <= 1024)).toBe(true);
    const chunks = fields.slice(1, -1).map(({ value }) => value);
    expect(chunks.join("\n")).toBe(lines.join("\n"));
});
