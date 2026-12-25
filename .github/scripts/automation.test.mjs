import { expect, test } from "bun:test";
import { changes, snapshot } from "./rule-changes.mjs";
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

function rules(list, config = "") {
    const files = {
        "repos.toml": catalog,
        "rule-options.toml": config,
        "parsed_data.json": JSON.stringify(list)
    };
    return snapshot((file) => files[file]);
}

test("the summary counts one rule per project and name, including release-only changes", () => {
    const older = { ...rule, value: "false" };
    const before = rules([rule, older, { ...rule, name: "removed" }]);
    expect(before.definitions.size).toBe(2);
    expect(changes(before, before)).toBe("No catalog changes.");
    const release = { minecraft: ["1.21"], url: null, version: "2" };
    const after = rules([{ ...rule, releases: [release] }, older, { ...rule, name: "added" }]);
    expect(changes(before, after).split("\n")).toEqual([
        "1 added, 1 updated, 1 removed",
        "New Minecraft versions • 1.21",
        "New mod releases • Sample 2",
        "Added • Sample / added",
        "Removed • Sample / removed",
        "Updated • Sample / one"
    ]);
    const manual = rules([rule, older], '[[options]]\ntype="String"\ncategory="command"\nrequired=["ops"]');
    expect(changes(rules([rule, older]), manual)).toBe(
        "0 added, 1 updated, 0 removed\nUpdated • Sample / one"
    );
});

test("a project gaining an existing Minecraft version does not announce a new game or repeat its release", () => {
    const source = {
        ...rule,
        repo: "other",
        releases: [],
        source: { url: "source", revision: "v1", minecraft: ["1.21"] }
    };
    const second = { ...rule, name: "two" };
    const before = rules([rule, second, source]);
    const releases = [{ minecraft: ["1.21"], url: "release", version: "2" }];
    const after = rules([{ ...rule, releases }, { ...second, releases }, source]);
    expect(changes(before, after).split("\n")).toEqual([
        "0 added, 2 updated, 0 removed",
        "Removed Minecraft versions • 1.20",
        "New mod releases • Sample 2",
        "Updated • Sample / one, Sample / two",
        "Support added • Sample 1.21"
    ]);
});

const env = {
    GITHUB_SERVER_URL: "https://github.com",
    GITHUB_REPOSITORY: "owner/repo",
    GITHUB_RUN_ID: "42",
    RULE_TOTAL: "23",
    RULE_CHANGES: "1 added, 2 updated, 3 removed",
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
