# Twin: Product Requirements Document

**Status:** draft for review · **Owner:** project author · **Last updated:** 2026-12-02

## 1. Problem

A payment service is mostly business rules: account checks, cut-off times, fees, rounding. A one-line change to one of those rules can silently change thousands of payments, and unit tests only catch the cases someone thought to write.

Comparing the old and new versions on the same input catches *everything* that changed. That's the "twin" idea. But a raw diff can't tell an intended change (the ticket asked for a new fee) from a regression (someone switched the rounding mode by mistake). So reviewers either drown in noise or stop looking.

**Twin** runs both versions side by side on a corpus of realistic payment files, and code finds every difference. A small local LLM then reads the ticket and the code diff and labels each group of differences as an *intended change* or a *probable regression*, with a reason.

## 2. Users

| User | Need |
|---|---|
| **MR author** | Know before review whether the change did only what the ticket asked. |
| **Reviewer** | See *what* changed in behaviour, grouped and explained, not 1,000 raw diffs. Approve intended changes so they stop showing up. |
| **Team lead / CI** | A pipeline gate that fails when a probable regression is found. |

## 3. Goals and non-goals

**Goals**
- G1. Detect behavioural differences between two versions of the payment service, deterministically.
- G2. Explain each group of differences in plain language, with a label and a confidence.
- G3. Report on the merge request and fail the pipeline on a probable regression.
- G4. Measure how well this works on a benchmark, and report the numbers honestly.
- G5. Run on a CPU laptop with a local model, with no API keys and no data leaving the machine.

**Non-goals**
- Real bank connectivity (EBICS, SWIFT), settlement, or accounting.
- Authentication, SSO or multi-tenancy.
- The full ISO 20022 schema. Only the fields listed in FR1 are supported.
- Replacing unit tests. Twin complements them.

## 4. Functional requirements

**FR1: payment-service**
- Accepts a pain.001 credit transfer file (XML) over HTTP and returns a pain.002 status report (XML).
- Validates each transaction:
  - IBAN: country length and mod-97 checksum.
  - BIC: format.
  - Amount: positive `BigDecimal`, with the decimal places the currency allows.
  - Currency: from the allowlist.
  - Requested execution date: not in the past, a business day, and less than one year ahead.
- Checks the group header (number of transactions and control sum).
- Rejects duplicate files by `MsgId`.
- Applies the cut-off time (16:00 Europe/Paris): after cut-off, execution moves to the next business day.
- Computes fees from configurable rules.
- Status codes are ISO external reason codes (AC01, RC01, AM03, AM05, AM10, AM12, AM18, DT01).

**FR2: corpus**
- Generates about 1,000 pain.001 files from a seed. The same seed always produces the same files.
- Includes the edge cases: invalid IBAN and BIC, cut-off boundary (15:59:59 / 16:00:00), rounding half-cent cases, zero-decimal currency (JPY), weekend and holiday dates, duplicate `MsgId`, control-sum mismatch, and large batches (500 transactions).

**FR3: twin**
- Starts the baseline image and the candidate image, each with its own database.
- Replays the corpus through both and removes noise (generated IDs, timestamps).
- Compares the pain.002 outputs field by field and groups differences by field and kind of change.
- Writes a JSON report.

**FR4: explainer**
- For each group of differences, makes one LLM call with the code diff, the ticket text and sample differences.
- Returns `label` (`intended_change` | `probable_regression`), `reason` and `confidence`.
- The JSON is validated, with one retry. The inputs are treated as untrusted.

**FR5: CI**
- A GitLab CI pipeline and a Jenkinsfile with the same stages: test, build both images, run twin, post the summary as a merge request comment, and fail if any probable regression is found.

**FR6: dashboard**
- An Angular web app that lists runs and shows the differences side by side with the model's label.
- A reviewer can approve a difference group. Approved groups become part of the baseline and are not reported again.

## 5. Non-functional requirements

- **NFR1. Deterministic.** Same corpus + same images = same differences. The service uses an injected clock, fixed in twin runs.
- **NFR2. Runs on a laptop.** CPU only, about 8 GB RAM. The model is `llama3.2:3b` through Ollama, and prompts are capped to fit a 4K context.
- **NFR3. No secrets in the repo.** Tokens come from CI variables or Azure Key Vault.
- **NFR4. Explainable code.** No framework or abstraction without a stated reason. Every design decision is written down in `architecture.md`.
- **NFR5. Tested.** Unit tests for every rule, and integration tests with Testcontainers. Tests and lint pass on every commit.
- **NFR6. Provider-agnostic LLM.** Any OpenAI-compatible endpoint works through configuration. Ollama is the default.

## 6. Success metrics (the benchmark)

The benchmark has 20 seeded merge requests on payment-service, each a real code change plus a short ticket text:
- 10 intended changes.
- 10 subtle regressions.
- **6 of the 20 are held out**: written before the prompt is tuned, and never used while tuning.

| Metric | Definition |
|---|---|
| **Detection rate** | Regression MRs for which twin finds at least one difference. This measures the corpus and the diff, with no model involved. |
| **Label accuracy** | MRs whose MR-level label is correct. An MR is labelled "regression" if any of its groups is labelled `probable_regression`. |
| **False alarms** | Intended-change MRs labelled as regressions. |
| **Missed regressions** | Regression MRs labelled as intended. |
| **Time per run** | Wall-clock time of twin plus the explainer for one MR, on the author's laptop. |

The **baseline** treats every difference as a regression, with no LLM. Twin only adds value if it cuts false alarms without missing regressions. Results are reported separately for the tuned and held-out sets. The README quotes only numbers produced by running the benchmark, including where the model does worse than the baseline.

## 7. Risks

| Risk | Mitigation |
|---|---|
| A 3B model labels poorly | The no-LLM baseline is always reported. Code-side signals (approved groups, ticket keywords shown to the model) do part of the work. |
| CPU inference is slow | One call per group, not per difference. Capped prompts. Approved groups skip the model. |
| Diff noise hides real changes | Explicit normalisation list, and a determinism test (twin of a version against itself must give 0 differences). |
| Small models loop in JSON mode | Reply-token cap, then one retry; after that the group is reported as "unexplained" (a lesson from ci-triage-bot). |
| Prompt injection through ticket or diff text | Inputs are wrapped and marked as data, and the model's output only sets a label. It never triggers actions. |
