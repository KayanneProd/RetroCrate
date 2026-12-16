#!/usr/bin/env bash
# Publishes files to the `data` branch, which the app downloads from. The branch is one commit,
# replaced each time, holding the latest copy of every published file: the files named here are
# replaced and the others (written by the other weekly jobs) are kept.
#   publish-data.sh <commit message> <file>...
set -euo pipefail
message="$1"; shift
remote="https://x-access-token:${GITHUB_TOKEN}@github.com/${GITHUB_REPOSITORY}.git"

rm -rf publish
if ! git clone -q --depth 1 --branch data "$remote" publish 2>/dev/null; then
  mkdir publish
fi
rm -rf publish/.git
cp "$@" publish/
cd publish
git init -q -b data
git config user.name "github-actions[bot]"
git config user.email "41898282+github-actions[bot]@users.noreply.github.com"
git add -A
git commit -q -m "$message"
git push -q -f "$remote" data
