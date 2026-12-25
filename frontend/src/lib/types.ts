import * as v from "valibot";

export const RuleSchema = v.object({
    name: v.string(),
    type: v.string(),
    conditions: v.array(v.string()),
    description: v.nullable(v.string()),
    value: v.any(),
    repo: v.string(),
    strict: v.boolean(),
    options: v.nullable(v.array(v.string())),
    extras: v.nullable(v.array(v.string())),
    source: v.optional(
        v.object({
            minecraft: v.array(v.string()),
            url: v.string(),
            revision: v.string()
        })
    ),
    releases: v.array(
        v.object({
            minecraft: v.array(v.string()),
            url: v.nullable(v.string()),
            published: v.nullish(v.string()),
            version: v.string()
        })
    ),
    translations: v.optional(
        v.array(
            v.object({
                language: v.string(),
                minecraft: v.array(v.string()),
                name: v.nullish(v.string()),
                description: v.nullish(v.string()),
                extras: v.nullish(v.array(v.string())),
                validators: v.nullish(v.array(v.string()))
            })
        )
    ),
    categories: v.nullable(v.array(v.string())),
    validators: v.nullable(v.array(v.string()))
});

export const RulesSchema = v.array(RuleSchema);

export type Rule = Omit<v.InferOutput<typeof RuleSchema>, "conditions"> & {
    id: string;
    legacyId?: string;
    localizedName?: string;
};
export type Rules = Rule[];
