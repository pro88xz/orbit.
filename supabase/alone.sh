#!/usr/bin/env bash
# Run before anything touches the live project. Each pull request lays its whole schema over the live database, so two of
# them that don't know about each other undo parts of one another. On 28 December 2026 that left two versions of
# publish_video behind, and nobody could post for three hours. So a pull request only goes live when it holds what is on
# main, and what every other open pull request changes under supabase/.
#   alone.sh <this pull request's number>     needs GH_TOKEN and GITHUB_REPOSITORY, and the whole history
set -euo pipefail
me=$1; bad=0
git fetch -q origin main
git merge-base --is-ancestor FETCH_HEAD HEAD || { echo "::error title=Main has moved on::Merge main into this pull request first. Nothing on the live project was changed."; bad=1; }
for n in $(gh api "repos/$GITHUB_REPOSITORY/pulls?state=open&per_page=100" --jq '.[].number'); do
  [ "$n" = "$me" ] && continue
  touches=$(gh api --paginate "repos/$GITHUB_REPOSITORY/pulls/$n/files?per_page=100" --jq '.[].filename' | grep -c '^supabase/' || true)
  [ "$touches" = 0 ] && continue
  git fetch -q origin "pull/$n/head"
  if git merge-base --is-ancestor FETCH_HEAD HEAD; then echo "#$n also changes the server, and this pull request contains it."
  else echo "::error title=Pull request $n also changes the server::Merge one of the two into the other, or finish #$n first. Nothing on the live project was changed."; bad=1; fi
done
[ "$bad" = 0 ] && echo "Nothing else is waiting to change the server."
exit "$bad"
