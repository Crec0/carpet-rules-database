#!/usr/bin/env bash
set -euo pipefail

cd "$(git rev-parse --show-toplevel)"
git add -- data/parsed_data.json data/scans.json data/versions.json
if git diff --cached --quiet; then
    echo "No changes. Skipping commit and deployment." >>"$GITHUB_STEP_SUMMARY"
    exit 0
fi

rules_changed=false
if ! git diff --cached --quiet -- data/parsed_data.json; then
    rules_changed=true
fi

git config user.name "github-actions[bot]"
git config user.email "41898282+github-actions[bot]@users.noreply.github.com"
git commit -m "Update published Carpet rules"
git push origin HEAD:main

# Pushes made with GITHUB_TOKEN need an explicit Pages dispatch.
if [[ "$rules_changed" == true ]]; then
    gh workflow run pages.yml --ref main
else
    echo "Only scan state changed. Skipping deployment." >>"$GITHUB_STEP_SUMMARY"
fi
