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

## Running it

```
benchmark/run.sh replay            # build the images and replay every MR once (about 1.5 min per MR), no model
benchmark/run.sh explain 07 08 ... # label saved replays with $LLM_MODEL (default llama3.2:3b)
benchmark/run.sh score             # results/benchmark-<model>.json and results/benchmark-baseline.json
```

`twin explain` labels a saved replay again without replaying, so tuning the prompt does not mean rebuilding
images. Only `change.patch` and `ticket.md` are given to twin; `expected.json` is read by `score.py` alone, and a
unit test checks that no `expected.json` content can reach a prompt.

## Tuning protocol

Written down before the third tuning run was scored, so it cannot be bent to fit the results:

1. Prompts are tuned on MRs 07–20 only. Each version is committed before it is run, and its scores are kept
   in `results/tuning/`.
2. At most three versions (v1–v3). Then the version with the most correct tuning MRs (ties: fewer false
   alarms) is run **once** on the held-out MRs 01–06.
3. The held-out result is reported as it comes out, next to the no-LLM baseline, even if it is worse.

Replays (the differences, with no model and no labels) of all 20 MRs were looked at. The first held-out
replays (02, 03) are where the "one change shows up as 5 to 9 groups" problem was first noticed; the
clustering fix (one model call per change) was then checked and documented on the tuning MRs (08, 10, 16,
18, 19, 20) and changed no labels. No held-out MR was labelled by any prompt before the final run.

## Results (llama3.2:3b on CPU, prompt v3 = commit 5001d17)

From `results/benchmark-llama3.2_3b.json` and `results/benchmark-baseline.json`. An MR is correct when it is
flagged exactly when it is a regression. The no-LLM baseline flags every MR with any difference.

| | Tuning (14) | Held-out (6) | All (20) | False alarms (of 10 intended) | Missed regressions (of 10) | Seconds per MR |
|---|---|---|---|---|---|---|
| No-LLM baseline | 6 | 3 | 9 | 10 | 1 | 36.5 |
| llama3.2:3b, v3 | 9 | 5 | 14 | 5 | 1 | 68.6 |

- **Detection by the diff:** 9 of 10 regressions produce at least one difference. MR 17 produces none, as
  expected, so both approaches miss it.
- **The model halves the false alarms (10 → 5) without missing a regression the diff can see**, at about
  twice the time per MR (replay ~36 s, plus one short ticket call and one call per change, ~6–60 s each).
- **Six held-out MRs is a small sample:** one MR moves the held-out score by 17 points. Read it as a
  direction, not a measured accuracy.
- **MR 06 is right for the wrong reason.** "Add the 2028 closing days" is a behaviour change; the model read it
  as none, so the no-behaviour-change rule flagged it. Catching that MR properly means noticing that Easter
  Monday 2027 moved, which the model was never asked about.
- **Where it fails:** reading the ticket. Tickets 11 ("change the AC01 text") and 12 ("lower the minimum fee")
  were read as no behaviour change, which made two false alarms. On MR 02 one of two changes was called a
  regression.

Tuning history (all on MRs 07–20, scores in `results/tuning/`):

| Prompt | What changed | Tuning correct | False alarms | Missed |
|---|---|---|---|---|
| v1 (cf4a673) | one call per change, label + reason | 8 | 5 | 1 |
| v2 (3b59dea) | "ticket asks" and "observed" before the label; Paris time shown | 7 | 2 | 5 |
| v3 (5001d17) | ticket read first; the no-behaviour-change rule applied in code | 9 | 4 | 1 |
