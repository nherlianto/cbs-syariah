#!/usr/bin/env bash
# Local factory: implements GitHub issues labelled agent:ready with headless Claude Code on this
# machine, then pushes a branch and opens a PR. A local replacement for .github/workflows/factory.yml.
#
#   scripts/factory.sh                 implement the lowest-numbered open issue labelled agent:ready
#   scripts/factory.sh --issue 11      implement issue 11 (it must be labelled agent:ready)
#   scripts/factory.sh --watch [SECS]  keep picking up labelled issues, checking every SECS (default 300)
#   scripts/factory.sh --check         check the tools and run ./gradlew build on origin/main
#
# The agent only edits, builds, tests and commits inside its own worktree; it has no gh access and
# cannot push. This script does everything that touches GitHub. Labels: agent:ready -> agent:working
# -> removed when the PR is open, or agent:failed with a comment saying why.
#
# Settings (environment): FACTORY_HOME (default ~/cbs-factory), JAVA_HOME (JDK 21),
# FACTORY_MAX_TURNS (default 100), FACTORY_TIME_LIMIT (default 60m).
set -euo pipefail

REPO_DIR=$(git -C "$(dirname "$0")/.." rev-parse --show-toplevel)
FACTORY_HOME=${FACTORY_HOME:-$HOME/cbs-factory}
# Default: the newest complete JDK 21 under ~/.local/share/jdks (skips partial extractions).
find_jdk21() {
  local j
  for j in $(ls -d "$HOME"/.local/share/jdks/jdk-21* 2>/dev/null | sort -rV); do
    [ -x "$j/bin/java" ] && { echo "$j"; return; }
  done
}
JAVA_HOME=${JAVA_HOME:-$(find_jdk21)}
MAX_TURNS=${FACTORY_MAX_TURNS:-100}
TIME_LIMIT=${FACTORY_TIME_LIMIT:-60m}
READY=agent:ready
WORKING=agent:working
FAILED=agent:failed
export JAVA_HOME PATH="$JAVA_HOME/bin:$PATH"

# What the agent may do without asking. Edits are limited to its worktree by --permission-mode
# acceptEdits; anything not listed here is refused, because nobody is there to approve it.
ALLOWED_TOOLS=(
  Read Glob Grep Edit Write MultiEdit Agent Skill TodoWrite ToolSearch
  "Bash(./gradlew:*)" "Bash(git status:*)" "Bash(git diff:*)" "Bash(git log:*)" "Bash(git show:*)"
  "Bash(git add:*)" "Bash(git commit:*)" "Bash(git restore:*)" "Bash(git mv:*)" "Bash(git rm:*)"
  "Bash(git ls-files:*)" "Bash(git grep:*)" "Bash(git rev-parse:*)" "Bash(git merge-base:*)"
  "Bash(ls:*)" "Bash(find:*)" "Bash(grep:*)" "Bash(rg:*)" "Bash(cat:*)" "Bash(head:*)" "Bash(tail:*)"
  "Bash(wc:*)" "Bash(sort:*)" "Bash(diff:*)" "Bash(mkdir:*)" "Bash(touch:*)" "Bash(mv:*)"
  "Bash(docker ps:*)" "Bash(docker logs:*)" "Bash(java -version)"
  "Bash(npm ci)" "Bash(npm run lint)" "Bash(npm run build)" "Bash(npm test:*)"
)

log() { printf '%s %s\n' "$(date '+%H:%M:%S')" "$*" >&2; }
die() { log "error: $*"; exit 1; }

check_tools() {
  local t
  for t in git gh claude docker timeout; do command -v "$t" >/dev/null || die "$t is not installed"; done
  [ -x "$JAVA_HOME/bin/java" ] || die "no JDK at $JAVA_HOME; set JAVA_HOME to a JDK 21"
  java -version 2>&1 | grep -q '"21' || die "$JAVA_HOME is not JDK 21"
  docker info >/dev/null 2>&1 || die "Docker is not running (Testcontainers needs it)"
  gh auth status >/dev/null 2>&1 || die "gh is not logged in; run: gh auth login"
}

ensure_labels() {
  gh label create "$WORKING" --color FBCA04 --description "The local factory is implementing this" --force >/dev/null
  gh label create "$FAILED" --color D93F0B --description "The local factory could not finish; see its comment" --force >/dev/null
}

# Make a fresh worktree for a branch off origin/main, replacing an old one of ours if present.
make_worktree() {
  local dir=$1 branch=$2
  git -C "$REPO_DIR" fetch -q origin main
  if [ -e "$dir" ]; then git -C "$REPO_DIR" worktree remove --force "$dir"; fi
  git -C "$REPO_DIR" worktree prune
  git -C "$REPO_DIR" worktree add -q -B "$branch" "$dir" origin/main
  # gradlew was once committed without its executable bit; core.fileMode=false keeps this chmod
  # from showing up as a change.
  chmod +x "$dir/gradlew"
}

check_build() {
  check_tools
  local dir="$FACTORY_HOME/check"
  mkdir -p "$FACTORY_HOME/logs"
  make_worktree "$dir" factory-check
  log "running ./gradlew build on origin/main in $dir"
  if (cd "$dir" && ./gradlew --no-daemon build) >"$FACTORY_HOME/logs/check.log" 2>&1; then
    log "build passed; the factory can run here"
  else
    tail -30 "$FACTORY_HOME/logs/check.log" >&2
    die "build failed on origin/main; see $FACTORY_HOME/logs/check.log"
  fi
  git -C "$REPO_DIR" worktree remove --force "$dir"
  git -C "$REPO_DIR" branch -q -D factory-check
}

# Mark the issue failed with a reason, keeping the worktree for inspection.
fail_issue() {
  local n=$1 reason=$2
  log "issue #$n failed: $reason"
  gh issue edit "$n" --remove-label "$WORKING" --add-label "$FAILED" >/dev/null || true
  gh issue comment "$n" --body "The local factory could not finish this issue.

$reason

Fix what is needed, then remove \`$FAILED\` and add \`$READY\` to try again." >/dev/null || true
  return 1
}

run_issue() {
  local n=$1 branch="agent/issue-$1" dir="$FACTORY_HOME/issue-$1"
  local logfile="$FACTORY_HOME/logs/issue-$1-$(date +%Y%m%d-%H%M%S).log"
  mkdir -p "$FACTORY_HOME/logs"

  local labels title body
  labels=$(gh issue view "$n" --json labels -q '[.labels[].name]|join(",")')
  case ",$labels," in *",$READY,"*) ;; *) die "issue #$n is not labelled $READY" ;; esac
  if git -C "$REPO_DIR" ls-remote --exit-code --heads origin "$branch" >/dev/null 2>&1; then
    gh issue edit "$n" --remove-label "$READY" >/dev/null
    gh issue edit "$n" --add-label "$WORKING" >/dev/null
    fail_issue "$n" "Branch \`$branch\` already exists on GitHub. Delete it or merge its PR first."
    return 1
  fi
  title=$(gh issue view "$n" --json title -q .title)
  body=$(gh issue view "$n" --json body -q .body)

  log "issue #$n: $title"
  gh issue edit "$n" --remove-label "$READY" --add-label "$WORKING" >/dev/null
  gh issue comment "$n" --body "The local factory has started on this issue." >/dev/null

  make_worktree "$dir" "$branch"
  local exclude
  exclude="$(git -C "$REPO_DIR" rev-parse --path-format=absolute --git-common-dir)/info/exclude"
  grep -qx '/.factory/' "$exclude" 2>/dev/null || echo '/.factory/' >>"$exclude"
  mkdir -p "$dir/.factory"

  local prompt
  prompt="Implement GitHub issue #$n in this repository. Its text is below.

Follow CLAUDE.md, GLOSSARY.md and the ADRs in docs/adr. Write tests first. Run ./gradlew build until it
passes; JDK 21 is on PATH and Docker is running for Testcontainers. Then run the spec-reviewer,
security-reviewer and test-reviewer subagents on your changes against origin/main, and fix what they find.

Commit your work on the current branch with clear commit messages. Do not push, do not open a pull
request, and do not use gh: the factory does that when you finish.

Last, write the pull request title (one line) to .factory/pr-title.txt and its body to
.factory/pr-body.md, using the pr skill's template, ending the body with the line: Closes #$n

If you cannot finish, commit only work that builds, and write what blocked you to .factory/blocked.md.

--- Issue #$n: $title ---
$body"

  log "running Claude Code in $dir (limit $TIME_LIMIT, $MAX_TURNS turns); log: $logfile"
  local rc=0
  (cd "$dir" && timeout "$TIME_LIMIT" claude -p "$prompt" --max-turns "$MAX_TURNS" \
      --permission-mode acceptEdits --allowedTools "${ALLOWED_TOOLS[@]}") >"$logfile" 2>&1 || rc=$?

  if [ -s "$dir/.factory/blocked.md" ]; then
    fail_issue "$n" "The agent reported it was blocked:

$(cat "$dir/.factory/blocked.md")"
    return 1
  fi
  [ "$rc" -eq 0 ] || { fail_issue "$n" "Claude Code stopped with exit code $rc (124 means the $TIME_LIMIT limit was reached)."; return 1; }
  [ "$(git -C "$dir" rev-list --count origin/main..HEAD)" -gt 0 ] || { fail_issue "$n" "The agent made no commits."; return 1; }
  [ -z "$(git -C "$dir" status --porcelain)" ] || { fail_issue "$n" "The agent left uncommitted changes."; return 1; }

  log "checking the build before pushing"
  (cd "$dir" && ./gradlew --no-daemon build) >>"$logfile" 2>&1 || { fail_issue "$n" "\`./gradlew build\` fails on the agent's last commit."; return 1; }

  local pr_title="$title" pr_body="$dir/.factory/pr-body.md"
  [ -s "$dir/.factory/pr-title.txt" ] && pr_title=$(head -1 "$dir/.factory/pr-title.txt")
  [ -s "$pr_body" ] || printf 'Implements #%s.\n\nCloses #%s\n' "$n" "$n" >"$pr_body"

  git -C "$dir" push -q -u origin "$branch"
  local url
  url=$(gh pr create --base main --head "$branch" --title "$pr_title" --body-file "$pr_body")
  gh issue edit "$n" --remove-label "$WORKING" >/dev/null
  gh issue comment "$n" --body "The local factory opened $url." >/dev/null
  log "issue #$n: opened $url"
  git -C "$REPO_DIR" worktree remove --force "$dir"
}

next_issue() {
  gh issue list --label "$READY" --state open --json number -q 'map(.number) | sort | .[0] // empty'
}

main() {
  case "${1:-}" in
    --check) check_build; return ;;
    --issue) [ -n "${2:-}" ] || die "--issue needs a number"; check_tools; ensure_labels; run_issue "$2"; return ;;
    --watch)
      check_tools; ensure_labels
      local every=${2:-300} n
      log "watching for issues labelled $READY every ${every}s; Ctrl-C to stop"
      while true; do
        n=$(next_issue)
        if [ -n "$n" ]; then run_issue "$n" || true; else sleep "$every"; fi
      done ;;
    "")
      check_tools; ensure_labels
      local n; n=$(next_issue)
      [ -n "$n" ] || { log "no open issue is labelled $READY"; return; }
      run_issue "$n" ;;
    *) die "unknown option: $1 (see the comment at the top of this script)" ;;
  esac
}

main "$@"
