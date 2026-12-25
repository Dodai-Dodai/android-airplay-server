#!/bin/bash
# Merge upstream into the current branch: merge-upstream.sh [commit]
# Exits non-zero, with the merge aborted, when a conflict needs a person.
set -euo pipefail
cd "$(dirname "$0")/.."
URL=https://github.com/jqssun/android-airplay-server.git
git fetch -q "$URL" main
target=${1:-$(git rev-parse FETCH_HEAD)}

if git merge-base --is-ancestor "$target" HEAD; then
    echo "already up to date with upstream"
    exit 0
fi

git merge --no-ff --no-commit "$target" || true
# upstream's workflows need its release secrets: never take them
git ls-files .github/workflows | sort -u | while read -r f; do
    [ "$f" = .github/workflows/sync-upstream.yml ] || git rm -q -f --ignore-unmatch -- "$f"
done
unmerged=$(git diff --name-only --diff-filter=U)
if [ -n "$unmerged" ]; then
    echo "conflicts:"
    echo "$unmerged"
    git merge --abort
    exit 1
fi
git commit -q -m "Merge upstream ${target:0:9}"
git log --oneline -1
