#!/usr/bin/env bash
# Local factory: takes GitHub issues through the stages in docs/sdlc.md with headless Claude Code on
# this machine. Each run does one stage and opens one PR; a person accepts the stage by merging it.
#
#   design   intent/issue-N/intent.md (the issue text) and spec.md
#   plan     intent/issue-N/plan.md
#   build    the code and its tests, then a review by a session that didn't write them
#
#   scripts/factory.sh                 do the next stage of the next issue
#   scripts/factory.sh --issue 11      do the next stage of issue 11
#   scripts/factory.sh --resume 11     finish an interrupted stage of issue 11, keeping its worktree
#   scripts/factory.sh --watch [SECS]  keep going, checking every SECS (default 300)
#   scripts/factory.sh --check         check the tools and run ./gradlew build on origin/main
#
# The agent only edits, builds, tests and commits inside its own worktree; it has no gh access and
# cannot push. This script does everything that touches GitHub. Labels: agent:ready -> agent:working
# -> agent:review while a PR waits for a person -> agent:working again once it is merged, and so on;
# or agent:failed with a comment saying why.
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
REVIEW=agent:review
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

# The reviewing session can look but not change anything.
REVIEW_TOOLS=(
  Read Glob Grep Agent
  "Bash(git diff:*)" "Bash(git log:*)" "Bash(git show:*)" "Bash(git status:*)" "Bash(git ls-files:*)"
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
  gh label create "$WORKING" --color FBCA04 --description "The local factory is working on a stage of this" --force >/dev/null
  gh label create "$REVIEW" --color 1D76DB --description "A stage PR is waiting for a person to merge it" --force >/dev/null
  gh label create "$FAILED" --color D93F0B --description "The local factory could not finish; see its comment" --force >/dev/null
}

# Make a fresh worktree for a branch off origin/main, replacing an old one of ours if present.
make_worktree() {
  local dir=$1 branch=$2
  fetch_main || return 1
  if [ -e "$dir" ]; then git -C "$REPO_DIR" worktree remove --force "$dir"; fi
  git -C "$REPO_DIR" worktree prune
  git -C "$REPO_DIR" worktree add -q -B "$branch" "$dir" origin/main || return 1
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
  set_label "$n" "$FAILED" || true
  gh issue comment "$n" --body "The local factory could not finish this issue.

$reason

Fix what is needed, then remove \`$FAILED\` and add \`$READY\` to try again." >/dev/null || true
  return 1
}

artifacts() { echo "intent/issue-$1"; }
on_main() { git -C "$REPO_DIR" cat-file -e "origin/main:$1" 2>/dev/null; }
fetch_main() { git -C "$REPO_DIR" fetch -q origin main || { log "cannot fetch origin/main"; return 1; }; }

# The stage an issue is at follows from which artifacts have been merged. Fetch first.
stage_of() {
  local a; a=$(artifacts "$1")
  if ! on_main "$a/spec.md"; then echo design
  elif ! on_main "$a/plan.md"; then echo plan
  else echo build; fi
}

branch_of() {
  case "$2" in build) echo "agent/issue-$1" ;; *) echo "agent/issue-$1-$2" ;; esac
}

# Leave exactly one of the factory's labels on the issue (or none, without a second argument).
set_label() {
  local n=$1 want=${2:-} l
  for l in "$READY" "$WORKING" "$REVIEW" "$FAILED"; do
    [ "$l" = "$want" ] || gh issue edit "$n" --remove-label "$l" >/dev/null 2>&1 || true
  done
  [ -z "$want" ] || gh issue edit "$n" --add-label "$want" >/dev/null
}

run_issue() {
  local n=$1 dir="$FACTORY_HOME/issue-$1" stage branch logfile
  local labels title body
  labels=$(gh issue view "$n" --json labels -q '[.labels[].name]|join(",")') || return 1
  case ",$labels," in
    *",$READY,"*|*",$REVIEW,"*) ;;
    *) die "issue #$n is not labelled $READY or $REVIEW" ;;
  esac
  title=$(gh issue view "$n" --json title -q .title) || return 1
  body=$(gh issue view "$n" --json body -q .body) || return 1

  fetch_main || return 1
  stage=$(stage_of "$n")
  branch=$(branch_of "$n" "$stage")
  mkdir -p "$FACTORY_HOME/logs"
  logfile="$FACTORY_HOME/logs/issue-$n-$stage-$(date +%Y%m%d-%H%M%S).log"

  if git -C "$REPO_DIR" ls-remote --exit-code --heads origin "$branch" >/dev/null 2>&1; then
    fail_issue "$n" "Branch \`$branch\` already exists on GitHub. Merge its PR to accept the $stage stage, or delete the branch to redo it."
    return 1
  fi
  # A merged spec whose concerns nobody decided is not an accepted spec.
  if [ "$stage" != design ] &&
      git -C "$REPO_DIR" show "origin/main:$(artifacts "$n")/spec.md" | grep -qi 'decision:[* ]*pending'; then
    fail_issue "$n" "\`$(artifacts "$n")/spec.md\` still has areas of concern marked \`Decision: pending\`. Record each owner's decision on main first."
    return 1
  fi

  log "issue #$n, $stage stage: $title"
  set_label "$n" "$WORKING" || return 1
  gh issue comment "$n" --body "The local factory has started the $stage stage of this issue." >/dev/null || true

  make_worktree "$dir" "$branch" || { fail_issue "$n" "Could not create the worktree."; return 1; }
  local exclude
  exclude="$(git -C "$REPO_DIR" rev-parse --path-format=absolute --git-common-dir)/info/exclude"
  grep -qx '/.factory/' "$exclude" 2>/dev/null || echo '/.factory/' >>"$exclude"
  mkdir -p "$dir/.factory"
  if [ "$stage" = design ]; then
    capture_intent "$n" "$dir" "$title" "$body" || { fail_issue "$n" "Could not commit intent.md."; return 1; }
  fi

  run_agent "$n" "$dir" "$logfile" "$(stage_prompt "$n" "$stage" "$title")" || return 1
  finish_stage "$n" "$stage" "$dir" "$branch" "$title" "$logfile"
}

# Record the issue text as it stood when the work was accepted; later edits to the issue don't count.
capture_intent() {
  local n=$1 dir=$2 title=$3 body=$4 a
  a=$(artifacts "$n")
  if [ -e "$dir/$a/intent.md" ]; then return 0; fi
  mkdir -p "$dir/$a"
  printf '# Intent: %s\n\nSource: issue #%s, captured %s.\n\n%s\n' \
    "$title" "$n" "$(date +%F)" "${body//$'\r'/}" >"$dir/$a/intent.md"
  git -C "$dir" add "$a/intent.md" && git -C "$dir" commit -q -m "Capture the intent of issue #$n"
}

# The instructions for one stage.
stage_prompt() {
  local n=$1 stage=$2 title=$3 a
  a=$(artifacts "$n")
  echo "This is the $stage stage of issue #$n ($title). docs/sdlc.md describes the stages. Follow CLAUDE.md,
GLOSSARY.md and the ADRs in docs/adr."
  echo
  case "$stage" in
    design) echo "Use the write-spec skill to turn $a/intent.md into $a/spec.md. Don't change any other file." ;;
    plan) echo "Use the write-plan skill to turn $a/intent.md and $a/spec.md into $a/plan.md. Don't change any
other file." ;;
    build) echo "Implement $a/plan.md so that every requirement in $a/spec.md is met. Both were accepted by a
person: don't edit intent.md or spec.md. If the work has to depart from the plan, update plan.md in the
same commit and say why. If it would have to depart from the spec, stop and report that you are blocked.

Write tests first. Run ./gradlew build until it passes; JDK 21 is on PATH and Docker is running for
Testcontainers. Then run the spec-reviewer, security-reviewer and test-reviewer subagents on your
changes against origin/main, and fix what they find.

Last, write the pull request title (one line) to .factory/pr-title.txt and its body to
.factory/pr-body.md, using the pr skill's template, ending the body with the line: Closes #$n" ;;
  esac
  echo "
Commit your work on the current branch with clear commit messages. Do not push, do not open a pull
request, and do not use gh: the factory does that when you finish.

If you cannot finish, commit only work that is sound, and write what blocked you to .factory/blocked.md."
}

# Run Claude Code headless in the worktree; mark the issue failed if it stops early or is blocked.
run_agent() {
  local n=$1 dir=$2 logfile=$3 prompt=$4 rc=0
  log "running Claude Code in $dir (limit $TIME_LIMIT, $MAX_TURNS turns); log: $logfile"
  (cd "$dir" && timeout "$TIME_LIMIT" claude -p "$prompt" --max-turns "$MAX_TURNS" \
      --permission-mode acceptEdits --allowedTools "${ALLOWED_TOOLS[@]}") >"$logfile" 2>&1 || rc=$?

  if [ -s "$dir/.factory/blocked.md" ]; then
    fail_issue "$n" "The agent reported it was blocked:

$(cat "$dir/.factory/blocked.md")"
    return 1
  fi
  [ "$rc" -eq 0 ] || { fail_issue "$n" "Claude Code stopped with exit code $rc (124 means the $TIME_LIMIT limit was reached)."; return 1; }
}

# Check that a stage changed only what it may, whatever the agent was told.
check_scope() {
  local n=$1 stage=$2 dir=$3 a outside
  a=$(artifacts "$n")
  case "$stage" in
    design) outside=$(changed_files "$dir" | grep -vxF -e "$a/intent.md" -e "$a/spec.md" || true) ;;
    plan) outside=$(changed_files "$dir" | grep -vxF -e "$a/plan.md" || true) ;;
    build) outside=$(changed_files "$dir" | grep '^intent/' | grep -vxF -e "$a/plan.md" || true) ;;
  esac
  [ -z "$outside" ] || { fail_issue "$n" "The $stage stage changed files it may not change:

$outside"; return 1; }
}
changed_files() { git -C "$1" diff --name-only --no-renames origin/main...HEAD; }

# Check the agent's result, push the branch and open the PR that a person accepts by merging.
finish_stage() {
  local n=$1 stage=$2 dir=$3 branch=$4 title=$5 logfile=$6 a
  a=$(artifacts "$n")
  [ "$(git -C "$dir" rev-list --count origin/main..HEAD)" -gt 0 ] || { fail_issue "$n" "The agent made no commits."; return 1; }
  [ -z "$(git -C "$dir" status --porcelain)" ] || { fail_issue "$n" "The agent left uncommitted changes."; return 1; }
  check_scope "$n" "$stage" "$dir" || return 1

  local pr_title pr_body="$dir/.factory/pr-body.md" file
  case "$stage" in
    build)
      log "checking the build before pushing"
      (cd "$dir" && ./gradlew --no-daemon build) >>"$logfile" 2>&1 || { fail_issue "$n" "\`./gradlew build\` fails on the agent's last commit."; return 1; }
      pr_title=$title
      [ ! -s "$dir/.factory/pr-title.txt" ] || pr_title=$(head -1 "$dir/.factory/pr-title.txt")
      [ -s "$pr_body" ] || printf 'Implements #%s.\n\nCloses #%s\n' "$n" "$n" >"$pr_body" ;;
    *)
      file=spec.md; pr_title="Spec: $title"
      if [ "$stage" = plan ]; then file=plan.md; pr_title="Plan: $title"; fi
      git -C "$dir" cat-file -e "HEAD:$a/$file" 2>/dev/null || { fail_issue "$n" "The agent did not commit $a/$file."; return 1; }
      # Written here, not by the agent, so that it never contains a keyword that closes the issue.
      {
        echo "The $stage stage of #$n. Review \`$a/$file\`; edit it on this branch if it is wrong."
        if [ "$stage" = design ]; then
          echo
          echo "Before merging, replace every \`Decision: pending\` with its owner's decision. The plan stage won't start while one is left."
        fi
        echo
        echo "**Merging this PR accepts it** and lets the factory start the next stage. Closing it stops the work."
      } >"$pr_body" ;;
  esac

  git -C "$dir" push -q -u origin "$branch" || { fail_issue "$n" "Could not push \`$branch\`."; return 1; }
  local url
  url=$(gh pr create --base main --head "$branch" --title "$pr_title" --body-file "$pr_body") ||
    { fail_issue "$n" "Pushed \`$branch\` but could not open its PR; open it by hand."; return 1; }
  [ "$stage" != build ] || review_pr "$n" "$dir" "$url" "$logfile"
  set_label "$n" "$REVIEW" || true
  gh issue comment "$n" --body "The local factory opened $url for the $stage stage. It is waiting for a person to review and merge it." >/dev/null || true
  log "issue #$n: opened $url"
  git -C "$REPO_DIR" worktree remove --force "$dir"
}

# A new session that didn't write the code reviews the PR by REVIEW.md. Its findings are advice for the
# person who merges: they never approve or block.
review_pr() {
  local n=$1 dir=$2 url=$3 logfile=$4 out="$2/.factory/review.md" a
  a=$(artifacts "$n")
  log "reviewing $url in a new session"
  if (cd "$dir" && timeout "$TIME_LIMIT" claude -p "Review the change in \`git diff origin/main...HEAD\` by the
instructions in REVIEW.md. You didn't write it. Its requirements are in $a/spec.md and its plan in $a/plan.md.
Change nothing. Reply with only the review, in Markdown: it is posted on the pull request." \
      --max-turns "$MAX_TURNS" --permission-mode dontAsk --allowedTools "${REVIEW_TOOLS[@]}") >"$out" 2>>"$logfile" && [ -s "$out" ]; then
    gh pr comment "$url" --body-file "$out" >/dev/null || log "could not post the review of $url"
  else
    cat "$out" >>"$logfile"
    gh pr comment "$url" --body "The factory's independent review did not finish, so this PR has not had one." >/dev/null || true
  fi
}

# Pick up an interrupted run (the machine slept, the shell was closed): keep the worktree, its commits
# and uncommitted changes, and let a new agent session finish the stage.
resume_issue() {
  local n=$1 dir="$FACTORY_HOME/issue-$1" branch stage logfile
  [ -d "$dir" ] || die "no worktree at $dir to resume; start over with --issue $n"
  branch=$(git -C "$dir" branch --show-current)
  case "$branch" in
    "agent/issue-$n") stage=build ;;
    "agent/issue-$n-design") stage=design ;;
    "agent/issue-$n-plan") stage=plan ;;
    *) die "$dir is on '$branch', not a branch of issue #$n" ;;
  esac
  if git -C "$REPO_DIR" ls-remote --exit-code --heads origin "$branch" >/dev/null 2>&1; then
    die "$branch is already on GitHub; nothing to resume"
  fi
  local title body
  title=$(gh issue view "$n" --json title -q .title)
  body=$(gh issue view "$n" --json body -q .body)
  mkdir -p "$FACTORY_HOME/logs" "$dir/.factory"
  logfile="$FACTORY_HOME/logs/issue-$n-$stage-$(date +%Y%m%d-%H%M%S)-resume.log"
  rm -f "$dir/.factory/blocked.md"

  log "resuming issue #$n, $stage stage: $title"
  set_label "$n" "$WORKING"
  gh issue comment "$n" --body "The local factory is resuming an interrupted $stage stage on this issue." >/dev/null
  if [ "$stage" = design ]; then capture_intent "$n" "$dir" "$title" "$body"; fi

  local prompt
  prompt="You are resuming an interrupted run: a previous session was working on this issue in this
worktree and was stopped before it finished. Its committed work is in \`git log origin/main..HEAD\` and
its unfinished changes are in \`git status\` and \`git diff\`. Review
what is there, and continue from where it stopped rather than starting over. The instructions it had:

$(stage_prompt "$n" "$stage" "$title")"
  run_agent "$n" "$dir" "$logfile" "$prompt" || return 1
  finish_stage "$n" "$stage" "$dir" "$branch" "$title" "$logfile"
}

# The next issue to work on: one labelled ready, or else one whose last stage has been merged. The
# second kind is recognised by its current stage never having had a PR, open, merged or closed.
next_issue() {
  local n candidates prs
  n=$(gh issue list --label "$READY" --state open --json number -q 'map(.number) | sort | .[0] // empty') || return 1
  if [ -n "$n" ]; then echo "$n"; return; fi
  candidates=$(gh issue list --label "$REVIEW" --state open --json number -q 'map(.number) | sort | .[]') || return 1
  [ -n "$candidates" ] || return 0
  fetch_main || return 1
  for n in $candidates; do
    prs=$(gh pr list --head "$(branch_of "$n" "$(stage_of "$n")")" --state all --json number -q length) || return 1
    if [ "$prs" = 0 ]; then echo "$n"; return; fi
  done
}

# The agents read the stage instructions from origin/main, so those must be merged.
check_flow() {
  local f
  fetch_main || die "origin/main is needed"
  for f in docs/sdlc.md REVIEW.md .claude/skills/write-spec/SKILL.md .claude/skills/write-plan/SKILL.md; do
    on_main "$f" || die "$f is not on origin/main yet; merge the staged flow first"
  done
}

prepare() { check_tools; check_flow; ensure_labels; }

main() {
  case "${1:-}" in
    --check) check_build; return ;;
    --issue) [ -n "${2:-}" ] || die "--issue needs a number"; prepare; run_issue "$2"; return ;;
    --resume) [ -n "${2:-}" ] || die "--resume needs a number"; prepare; resume_issue "$2"; return ;;
    --watch)
      prepare
      local every=${2:-300} n
      log "watching for issues labelled $READY and for merged stages every ${every}s; Ctrl-C to stop"
      while true; do
        # A failure (GitHub unreachable) must neither end the watch nor turn it into a busy loop.
        n=$(next_issue) || n=""
        if [ -z "$n" ] || ! (run_issue "$n"); then sleep "$every"; fi
      done ;;
    "")
      prepare
      local n; n=$(next_issue)
      [ -n "$n" ] || { log "no issue is labelled $READY or has a newly merged stage"; return; }
      run_issue "$n" ;;
    *) die "unknown option: $1 (see the comment at the top of this script)" ;;
  esac
}

# Sourcing the script (to test its functions) runs nothing.
if [ "${BASH_SOURCE[0]}" = "$0" ]; then main "$@"; fi
