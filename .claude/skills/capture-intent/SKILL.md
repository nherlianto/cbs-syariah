---
name: capture-intent
description: Turn an idea, a complaint or an incident into an intent, filed as a GitHub issue the factory can pick up. Use when the user wants to propose, scope or file new work for this system.
---
An intent says what is wanted and why, in the originator's own terms. It does not design the solution.

1. Talk it through with the user. Ask only about gaps that would change what gets built.
2. Check the open issues and `intent/` for work that already covers it or that it depends on.
3. Draft the issue in this form, using the terms in `GLOSSARY.md`:

   ```markdown
   ## Problem
   Who has it, and what happens today. For an incident: what was seen, when, and its effect.

   ## Proposed outcome
   What is true when this is done, as numbered acceptance criteria that a test could check.

   ## Affected users and systems
   Roles, tenants, modules.

   ## Constraints
   Regulation, fatwa, ADRs, dependencies on other issues, and what is out of scope.

   ## Open questions
   What the originator doesn't know yet. "None" is a valid answer.
   ```

4. Show the draft and correct it until the user agrees with it. Then create the issue with `gh issue create`.
5. Leave the `agent:ready` label to the user: adding it is how a person accepts the intent.

Never put real customer data in an issue (ADR 0007).
