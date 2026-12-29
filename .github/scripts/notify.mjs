import { appendFileSync, readFileSync } from "node:fs";
import { pathToFileURL } from "node:url";
import site from "../../data/site.json" with { type: "json" };

function storedTotal() {
    try {
        const rules = JSON.parse(
            readFileSync(new URL("../../data/parsed_data.json", import.meta.url), "utf8")
        );
        return new Set(rules.map((rule) => JSON.stringify([rule.repo, rule.name]))).size;
    } catch {
        return "Unavailable";
    }
}

function deploymentStatus(env) {
    if (env.UPDATE_RESULT === "failure") {
        return "Update failed. Deployment not started.";
    }
    if (env.BUILD_RESULT !== "success") {
        return env.BUILD_RESULT === "cancelled"
            ? "Build cancelled. Deployment not started."
            : "Build failed. Deployment not started.";
    }
    switch (env.DEPLOY_RESULT) {
        case "success":
            return "Deployed successfully";
        case "failure":
            return "Deployment failed";
        case "cancelled":
            return "Deployment cancelled";
        default:
            return "Deployment skipped";
    }
}

function changeFields(message) {
    // Discord limits each field to 1024 characters. Keep the full summary in Actions.
    const name = "Rule changes since the last deployment";
    const fields = [];
    let value = "";
    for (const line of message.split("\n")) {
        if (value && value.length + line.length + 1 > 1024) {
            fields.push({ name, value });
            value = "";
        }
        value = value ? value + "\n" + line : line;
    }
    fields.push({ name, value });
    return fields;
}

export function summary(env) {
    const url = `${env.GITHUB_SERVER_URL}/${env.GITHUB_REPOSITORY}/actions/runs/${env.GITHUB_RUN_ID}`;
    return {
        username: site.shortName + " Generator",
        avatar_url: env.CARPET_RULES_AVATAR_URL || undefined,
        allowed_mentions: { parse: [] },
        embeds: [
            {
                title: site.name,
                url,
                color: env.DEPLOY_RESULT === "success" ? 0x52976d : 0xcc5544,
                fields: [
                    { name: "Total rules", value: String(env.RULE_TOTAL || storedTotal()) },
                    ...changeFields(env.RULE_CHANGES || "Unavailable"),
                    { name: "GitHub Pages", value: deploymentStatus(env) }
                ],
                timestamp: new Date().toISOString()
            }
        ]
    };
}

export async function notify(env, send = fetch) {
    const payload = summary(env);
    const [embed] = payload.embeds;
    const lines = embed.fields.map((field) => "**" + field.name + "**  " + field.value);
    if (env.GITHUB_STEP_SUMMARY) {
        appendFileSync(env.GITHUB_STEP_SUMMARY, lines.join("  \n") + "\n");
    }
    if (!env.CARPET_RULES_WEBHOOK_URL) {
        return;
    }
    try {
        const response = await send(env.CARPET_RULES_WEBHOOK_URL, {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify(payload),
            signal: AbortSignal.timeout(10000)
        });
        if (!response.ok) {
            console.warn("::warning::Discord returned HTTP " + response.status);
        }
    } catch {
        console.warn("::warning::Discord notification could not be delivered.");
    }
}

if (import.meta.url === pathToFileURL(process.argv[1]).href) {
    await notify(process.env);
}
