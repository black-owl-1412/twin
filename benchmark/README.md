# Benchmark MRs

Each directory is one merge request against `payment-service`:

- `change.patch`: the code change (`git apply`-able on the repository root).
- `ticket.md`: the ticket the change claims to implement, as a reviewer would see it.
- `expected.json`: the truth for scoring: `label` (`intended_change` or `regression`), `heldout`, and the `rule` touched. **Never shown to the model.**

MRs 01–06 are the **held-out set** (3 intended changes, 3 regressions). They were written and committed before the explainer prompt existed, and they are never used while tuning it. `git log -- benchmark/mrs/01-*` shows the commit predates the first prompt commit.
