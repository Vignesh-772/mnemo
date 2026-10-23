#!/bin/bash
# Reports free disk space. With --clean, frees space in a fixed order, stopping
# as soon as TARGET_GB are free. Every step only removes things that rebuild
# themselves; a worktree is removed only when nothing in it could be lost.
#   tools/disk_guard.sh            report; exit 1 if below MIN_GB
#   tools/disk_guard.sh --clean    clean until TARGET_GB free
MIN_GB=${MIN_GB:-15}
TARGET_GB=${TARGET_GB:-25}
REPO="$(cd "$(dirname "$0")/.." && pwd)"
LOG="$REPO/tools/disk_guard.log"

free_gb() { df -g /System/Volumes/Data | awk 'NR==2 {print $4}'; }
enough() { [ "$(free_gb)" -ge "$TARGET_GB" ]; }
say() { echo "disk: $*" | tee -a "$LOG"; }

if [ "${1:-}" != "--clean" ]; then
  echo "disk: $(free_gb) GB free (min $MIN_GB)"
  [ "$(free_gb)" -ge "$MIN_GB" ]; exit $?
fi

say "$(date '+%F %T') start, $(free_gb) GB free"

# 1. Our own build output.
rm -rf "$REPO"/android/build "$REPO"/android/app/build "$REPO"/ios/build
rm -rf "$HOME"/Library/Developer/Xcode/DerivedData/Mnemo-*
xcrun simctl delete unavailable 2>/dev/null
say "own outputs cleared, $(free_gb) GB free"; enough && exit 0

# 2. Docker build cache only. Images, containers and volumes (local databases) stay.
if docker info >/dev/null 2>&1; then docker builder prune -af >/dev/null 2>&1; fi
say "docker build cache pruned, $(free_gb) GB free"; enough && exit 0

# 3. Gradle's build cache. Daemons are left running: other sessions may be
#    mid-build, and a missing cache entry only means a rebuild.
rm -rf "$HOME"/.gradle/caches/build-cache-*
say "gradle build cache cleared, $(free_gb) GB free"; enough && exit 0

# 4. Nix: unreachable paths first; old generations only if still short.
if command -v nix-collect-garbage >/dev/null; then
  nix-collect-garbage >/dev/null 2>&1
  say "nix garbage collected, $(free_gb) GB free"; enough && exit 0
  nix-collect-garbage --delete-older-than 14d >/dev/null 2>&1
  say "nix generations older than 14d deleted, $(free_gb) GB free"; enough && exit 0
fi

# 5. Unused git worktrees. Never --force. A worktree goes only if it is not the
#    main one, is clean, has nothing unpushed, has no process inside it and has
#    not been touched for 3 days. Each removal is logged so it can be re-added.
cwds=$(lsof -a -d cwd -Fn 2>/dev/null | sed -n 's/^n//p')
find "$HOME" -maxdepth 5 \( -name Library -o -name node_modules -o -name .Trash \) -prune -o -type d -name .git -print 2>/dev/null |
while read -r gitdir; do
  repo=$(dirname "$gitdir")
  git -C "$repo" worktree prune 2>/dev/null
  git -C "$repo" worktree list --porcelain 2>/dev/null | sed -n 's/^worktree //p' | tail -n +2 |
  while read -r wt; do
    [ -d "$wt" ] || continue
    [ -z "$(git -C "$wt" status --porcelain 2>/dev/null)" ] || continue
    if git -C "$wt" rev-parse '@{u}' >/dev/null 2>&1; then
      [ "$(git -C "$wt" rev-list --count '@{u}..HEAD')" = 0 ] || continue
    else
      [ -n "$(git -C "$wt" branch -r --contains HEAD 2>/dev/null)" ] || continue
    fi
    printf '%s\n' "$cwds" | grep -q "^$wt" && continue
    [ -z "$(find "$wt" -maxdepth 3 -mtime -3 -not -path '*/.git*' -print -quit 2>/dev/null)" ] || continue
    branch=$(git -C "$wt" rev-parse --abbrev-ref HEAD); sha=$(git -C "$wt" rev-parse HEAD)
    if git -C "$repo" worktree remove "$wt" 2>/dev/null; then
      say "removed worktree $wt (repo $repo, branch $branch, $sha)"
    fi
  done
done
say "done, $(free_gb) GB free"
