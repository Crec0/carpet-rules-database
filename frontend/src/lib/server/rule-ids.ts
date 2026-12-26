import { createHash } from "node:crypto";
import { parse } from "valibot";
import { RulesSchema, type Rules } from "../types";

const boxedNames = new Map(
    Object.entries({
        boolean: "Boolean",
        byte: "Byte",
        short: "Short",
        int: "Integer",
        long: "Long",
        float: "Float",
        double: "Double",
        char: "Character"
    })
);

export function identifyRules(input: unknown): Rules {
    const ids = new Set<string>();
    return parse(RulesSchema, input).map(({ conditions, ...rule }) => {
        const { type } = rule;
        // Use the generator's rule identity. Publishing another release must not change a link.
        const idFor = (fieldType: string) =>
            createHash("sha256")
                .update(
                    JSON.stringify([
                        rule.repo,
                        rule.name,
                        fieldType,
                        conditions,
                        rule.description,
                        rule.value,
                        rule.strict,
                        rule.categories,
                        rule.options,
                        rule.extras,
                        rule.validators
                    ])
                )
                .digest("hex")
                .slice(0, 20);
        const id = idFor(type);
        if (ids.has(id)) {
            throw new Error(`Duplicate rule ID for ${rule.repo}/${rule.name}`);
        }
        ids.add(id);
        // Links copied before the generator normalized Java wrappers still resolve.
        const boxed = boxedNames.get(type);
        return boxed ? { ...rule, id, legacyId: idFor(boxed) } : { ...rule, id };
    });
}
