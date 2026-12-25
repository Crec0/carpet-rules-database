#!/usr/bin/env bash
set -euo pipefail

# Compare deployed inputs, including every commit in a push or delayed dispatch.
# Keep these paths in sync with the push filter in pages.yml.
inputs=(
    frontend/src
    frontend/static
    frontend/package.json
    frontend/bun.lockb
    frontend/tsconfig.json
    frontend/vite.config.ts
    data/parsed_data.json
    data/repos.toml
    data/rule-options.toml
    CNAME
)

runs="repos/$GITHUB_REPOSITORY/actions/workflows/pages.yml/runs"
base=$(gh api "$runs?branch=main&status=success&per_page=1" \
    --jq '.workflow_runs[0].head_sha // empty')

if [[ -n "$base" ]] && ! git cat-file -e "$base^{commit}" 2>/dev/null; then
    # A force push can make the previous deployment unreachable.
    if ! git fetch --no-tags --depth=1 origin "$base"; then
        echo "::warning::Previous commit unavailable. Building without a baseline."
        base=""
    fi
fi

if [[ -n "$base" ]] && git diff --quiet "$base" HEAD -- "${inputs[@]}"; then
    echo "No site changes since $base." >>"$GITHUB_STEP_SUMMARY"
    echo "changed=false" >>"$GITHUB_OUTPUT"
else
    echo "changed=true" >>"$GITHUB_OUTPUT"
    echo "base=$base" >>"$GITHUB_OUTPUT"
fi
