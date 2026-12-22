# Review instructions

Review the change against `spec.md` and `plan.md` in its `intent/issue-N/` folder, and against `CLAUDE.md`. If it has no such folder, use its issue or PR description. Findings are advice: a person decides whether to merge.

## Passes

Tag each finding with its pass.

- **Bugs**: wrong results, races, broken error paths, transactions that commit half the work.
- **Security**: tenant isolation (`tenant_id` in every key, forced row-level security, no tenant taken from a request), access checks, injection, secrets, customer data in logs.
- **Compliance**: every requirement in the spec is met and has a test that proves it. The ledger invariants, sharia rules, maker-checker and audit rules in `CLAUDE.md` hold. The diff matches the plan, or the plan was updated.

## Severity

- **Important**: wrong money or balances, a sharia rule broken, a tenant or access leak, an unmet requirement, lost or missing audit, a golden figure changed without a sign-off, an existing test weakened.
- **Nit**: anything else. Report at most five, and give the rest as a count.

## Do not report

- What the build already enforces: compilation, module boundaries, formatting, lint.
- Generated files: `package-lock.json`, the Gradle wrapper.

## Form

Start with one line giving the number of Important findings. Then list each finding with its severity, pass, `file:line`, what goes wrong and when, and a suggested fix. Only report what you checked in the code.
