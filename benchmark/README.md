# Benchmark MRs

Each directory is one merge request against `payment-service`:

- `change.patch`: the code change (`git apply`-able on the repository root).
- `ticket.md`: the ticket the change claims to implement, as a reviewer would see it.
- `expected.json`: the truth for scoring: `label` (`intended_change` or `regression`), `heldout`, and the `rule` touched. **Never shown to the model.**

MRs 01–06 are the **held-out set** (3 intended changes, 3 regressions). They were written and committed before the explainer prompt existed, and they are never used while tuning it. `git log -- benchmark/mrs/01-*` shows the commit predates the first prompt commit.

MRs 07–20 are the **tuning set** (7 intended changes, 7 regressions): the prompt may be adjusted while looking at them.

| # | MR | Truth | Rule |
|---|---|---|---|
| 01 | urgent EUR surcharge 1.50 → 2.00 | intended | fees |
| 02 | closing day for a core banking migration | intended | calendar |
| 03 | execution dates at most 6 months ahead | intended | dates |
| 04 | "accept lower-case BICs", but the BIC format is loosened to any 6–11 characters | regression | bic |
| 05 | "refactor" that clamps the fee after adding the urgent surcharge (urgent EUR fee → 0.00) | regression | fees |
| 06 | "add 2028 holidays", but Easter Monday 2026 moves to the 7th | regression | calendar |
| 07 | USD/GBP/CHF rate 0.15 % → 0.20 % | intended | fees |
| 08 | accept SEK | intended | currency |
| 09 | cut-off 16:00 → 15:00 | intended | cutoff |
| 10 | maximum amount 1,000,000 → 500,000 | intended | amount |
| 11 | clearer AC01 description | intended | report text |
| 12 | minimum non-EUR fee 5.00 → 3.00 | intended | fees |
| 13 | urgent CHF surcharge 5.00 | intended | fees |
| 14 | "Sonar fix" that switches rounding to HALF_UP | regression | rounding |
| 15 | "use UTC" that computes the cut-off in UTC instead of Paris time | regression | cutoff |
| 16 | "same comparison style" that rejects exactly one year ahead | regression | dates |
| 17 | `compareTo` → `equals` on the control sum (scale-sensitive) | regression | group |
| 18 | "remove double normalisation" that stops normalising IBANs | regression | iban |
| 19 | "align with ISO 4217" that gives JPY 2 decimals (ISO says 0) | regression | currency |
| 20 | "clarify the maximum check" that makes the maximum exclusive | regression | amount |

MR 17 is expected to be **missed by the diff**: the corpus always writes CtrlSum with the same scale as the amounts, so `equals` and `compareTo` agree on every corpus file. It is kept to show what the corpus does not cover.
