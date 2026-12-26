export default {
    extends: ["stylelint-config-recommended"],
    overrides: [
        {
            files: ["**/*.svelte"],
            customSyntax: "postcss-html",
            rules: {
                "selector-pseudo-class-no-unknown": [true, { ignorePseudoClasses: ["global"] }]
            }
        }
    ]
};
