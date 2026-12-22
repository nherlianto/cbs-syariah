---
name: write-spec
description: Write intent/issue-N/spec.md from intent.md, the design stage of docs/sdlc.md. Use when asked for the spec or the design of an issue.
---
The spec records what was decided, next to the intent that records what was asked. A person accepts it by merging it, so write it for that reader.

1. Read `intent.md`, `CLAUDE.md`, `GLOSSARY.md`, the ADRs it touches, and the code it would change.
2. Write `spec.md` beside it:

   ```markdown
   # Spec: <title>

   From: intent.md (issue #N).

   ## Requirements
   R1. ... Each one testable. Cover every acceptance criterion in the intent, and name the one it covers.

   ## Design
   Modules and their public APIs, tables, endpoints, events, error cases. Decisions, not code.

   ## How each constraint is met
   | Constraint | Met by |

   ## Out of scope

   ## Areas of concern
   C1. <the concern, the options, and the one you recommend>
   Owner: product | sharia (DPS) | accounting | security | compliance
   Decision: pending
   ```

3. In "How each constraint is met", go through the tenancy invariants, ledger invariants, sharia rules, compliance constraints and golden-test rules in `CLAUDE.md`. Give a row to each one the change touches.
4. Raise an area of concern, and don't settle it yourself, when:
   - the intent has an open question, or contradicts an ADR or a rule in `CLAUDE.md`;
   - two rules can't both be met;
   - the change needs a DPS approval, a fatwa reading, an accounting treatment or a golden figure that isn't in the repository. Never invent one.

   Write "None" when there are none. Only the owner replaces `Decision: pending`.
5. If the design makes an architectural decision, say which ADR has to be added or changed. The build stage writes it.
