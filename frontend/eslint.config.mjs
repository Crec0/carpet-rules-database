import js from "@eslint/js";
import { defineConfig } from "eslint/config";
import svelte from "eslint-plugin-svelte";
import globals from "globals";
import ts from "typescript-eslint";

export default defineConfig(
    js.configs.recommended,
    {
        files: ["**/*.ts", "**/*.svelte"],
        extends: [ts.configs.recommended],
        rules: {
            "@typescript-eslint/no-unused-vars": ["error", { ignoreRestSiblings: true }]
        }
    },
    ...svelte.configs.recommended,
    {
        files: ["**/*.svelte", "**/*.svelte.ts"],
        languageOptions: {
            globals: { ...globals.browser, __BUILD_INFO__: "readonly" },
            parserOptions: { parser: ts.parser }
        },
        // Static links and shallow URL updates use the custom domain root (paths.relative is false).
        rules: { "svelte/no-navigation-without-resolve": ["error", { ignoreLinks: true, ignoreGoto: true }] }
    },
    {
        files: ["**/*.mjs", "frontend/vite.config.ts", "**/*.server.ts", "**/server/**/*.ts"],
        languageOptions: { globals: globals.node }
    },
    {
        rules: {
            curly: ["error", "all"],
            "no-nested-ternary": "error",
            "newline-per-chained-call": ["error", { ignoreChainWithDepth: 2 }]
        }
    }
);
