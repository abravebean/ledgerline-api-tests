#!/usr/bin/env bash
# Moves the Ledgerline pin in .github/ledgerline.ref to a branch, tag or commit SHA.
#   .github/scripts/bump-ledgerline.sh            # latest main
#   .github/scripts/bump-ledgerline.sh v1.2.0     # a tag
#   .github/scripts/bump-ledgerline.sh 3464512... # a full commit SHA
# Then commit the change and open a PR: CI on that PR runs the suite against the new pin.
set -euo pipefail

repo_url="https://github.com/abravebean/Bank-automation-test-bench"
ref="${1:-main}"
file="$(git rev-parse --show-toplevel)/.github/ledgerline.ref"

if [[ "$ref" =~ ^[0-9a-f]{40}$ ]]; then
  sha="$ref"
else
  # A tag resolves through its peeled ^{} line (annotated tags); a branch resolves directly.
  sha="$(git ls-remote "$repo_url" "refs/tags/$ref^{}" "refs/tags/$ref" "refs/heads/$ref" | awk 'NR==1 {print $1}')"
fi
if [[ ! "$sha" =~ ^[0-9a-f]{40}$ ]]; then
  echo "Could not resolve '$ref' in $repo_url" >&2
  exit 1
fi

old="$(grep -v '^#' "$file" | grep -m1 -E '^[0-9a-f]{40}$' || true)"
if [[ "$old" == "$sha" ]]; then
  echo "Already pinned to $sha"
  exit 0
fi
grep '^#' "$file" > "$file.tmp"
echo "$sha" >> "$file.tmp"
mv "$file.tmp" "$file"
echo "Ledgerline pin: ${old:-none} -> $sha ($ref)"
echo "Changes: $repo_url/compare/${old:-main}...$sha"
