# How work flows

This repository follows Anthropic's [AI-native SDLC playbook](https://claude.com/resources/articles/the-ai-native-sdlc-playbook). Claude does the work of each stage and commits an artifact that the next stage reads. A person accepts each artifact before the next stage starts.

| Stage | Claude produces | A person accepts it by |
|---|---|---|
| Plan | a GitHub issue in the intent format (`/capture-intent`) | adding the `agent:ready` label |
| Design | `intent/issue-N/intent.md` (the issue as accepted) and `spec.md` | deciding its areas of concern, then merging the "Spec:" PR |
| Build: plan | `intent/issue-N/plan.md` | merging the "Plan:" PR |
| Build: code, and Test | code, tests, a passing `./gradlew build`, reviewed by three subagents | see Deploy |
| Deploy | a PR, with a review by a separate session following `REVIEW.md` | merging the PR, which closes the issue |
| Maintain | an incident or finding, written up with `/capture-intent` | adding `agent:ready`: it goes round again |

`scripts/factory.sh --watch` runs Design to Deploy. It works out the stage from the artifacts on `main`, and starts the next one when a stage's PR has been merged.

## Rules

- **Merging is the approval.** Agents never merge. Git history and the PRs are the record of who accepted what.
- **Concerns go to their owner.** `spec.md` lists what Claude may not settle (sharia, accounting, security, compliance, product) as `Decision: pending`. The factory won't plan or build while one is left.
- **Each stage stays in its lane.** The factory rejects a design or plan run that touches other files, and a build that edits `intent.md` or `spec.md`.
- **The plan stays true.** Code that departs from `plan.md` updates it in the same commit. A departure from the spec goes back to a person.
- **To change an artifact under review**, edit it on its PR branch. To redo a stage, close the PR, delete its branch, and add `agent:ready`.
- **A mistake made twice** goes into `CLAUDE.md`, or into a hook if it must never happen.

Small changes made with Claude in an interactive session can skip the artifacts, but not the PR. Anything touching the ledger, tenancy, access, sharia rules or compliance goes through every stage.

## Not adopted yet

- **Evals in CI**: rerunning past tasks when `CLAUDE.md`, `.claude/` or `REVIEW.md` changes. Needs CI that can run Claude Code and a budget.
- **Release gates and deployment tools**: there is no deployment pipeline yet. Production approval will be a hook that fails closed.
- **Monitoring that writes its own intents**: needs a production system to watch.
