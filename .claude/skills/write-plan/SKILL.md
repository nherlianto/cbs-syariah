---
name: write-plan
description: Write intent/issue-N/plan.md from an accepted spec, the plan step of docs/sdlc.md. Use when asked to plan the implementation of an issue that has a spec.md.
---
Someone who has read only `intent.md`, `spec.md` and this plan must be able to implement it.

1. Read both files and the code they touch. The decisions recorded in the spec are settled.
2. Write `plan.md` beside them:

   ```markdown
   # Plan: <title>

   From: intent.md and spec.md (issue #N).

   ## Files that change
   Path, and what changes in it. New Flyway migrations are named without a fixed number if others are in flight.

   ## Order of work
   1. ... (R1, R2). Each step builds and passes its tests on its own, tests first.

   ## Risks
   What could break, the riskiest step, and the alternatives not taken. Cite the spec's concerns (C1).

   ## Proof
   | Requirement | Test that proves it |
   ```

3. Every requirement has a row in "Proof". Include the cross-tenant tests, and golden, jqwik or EOD scenario tests where `CLAUDE.md` calls for them.
4. If the spec turns out to be wrong or impossible, report that you are blocked instead of planning around it.
