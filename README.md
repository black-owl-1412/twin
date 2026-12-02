# Twin

**Regression testing for a payment service, with a local LLM that explains the differences.**

When a merge request changes the payment service, Twin runs the last release and the new version side by
side. It replays the same 1,000 ISO 20022 payment files (pain.001) through both, compares the status reports
they send back (pain.002) field by field, and asks a small local model one question per change it finds:
*is this what the ticket asked for, or a probable regression?* The verdict is posted on the merge request,
and the pipeline fails on a probable regression.

**Code finds the differences; the model only explains them.** The diff is deterministic and tested; the
model never decides what is compared, only how a difference is labelled, and its answer is validated.

## Run it

```bash
docker compose up --build
```

Then open **http://localhost:8090**. That one command:

1. builds the payment service, the same service with a benchmark merge request applied (a fee change), and Twin;
2. pulls `llama3.2:3b` into an Ollama container (about 2 GB, once);
3. runs a self-check (the service against itself: 0 differences), then the merge request, with the model
   labelling what changed;
4. serves the dashboard, where you can open each run and approve a change as the new baseline.

Needs Docker with Compose and about 8 GB of memory. Everything runs locally on the CPU: no API key, no paid
service. The first run takes a while (image builds and the model download). Measured on an 8 GB laptop: the
self-check replay takes under a minute, and the merge request about two and a half minutes (54 s of replay, 85 s
for its one model call).

## How it works

```mermaid
flowchart LR
    MR["Merge request<br/>(code diff + ticket)"] --> Build["Build the MR's<br/>payment-service image"]
    Release["Last release image"] --> Run
    Build --> Run
    subgraph Run["twin run"]
        direction TB
        Replay["Replay 1,000 pain.001 files<br/>through both versions<br/>(Testcontainers, each with its Postgres)"]
        Diff["Flatten each pain.002, diff field by field,<br/>group the differences, cluster the groups<br/>that hit the same transactions into changes"]
        Explain["Explainer (llama3.2:3b via Ollama):<br/>read the ticket, then one call per change"]
        Replay --> Diff --> Explain
    end
    Run --> Report["report.json + summary.md"]
    Report --> Note["MR note (GitLab API)<br/>job fails on a probable regression"]
    Report --> Dash["Dashboard (Angular)<br/>approve a change as the new baseline"]
    Dash --> Approvals["twin-approvals.json<br/>(committed; the next run skips approved changes)"]
```

| Part | What it is |
|---|---|
| [`payment-service/`](payment-service) | Spring Boot 3, Java 21. Takes a pain.001 file, applies real-world rules (IBAN mod-97, BIC format, currency allowlist, amount limits, business-day calendar, a 16:00 Paris cut-off, fees rounded half-even, duplicate files in PostgreSQL) and answers with a pain.002 status report. |
| [`corpus/`](corpus) | A seeded generator: 1,000 files, 695 valid, 5 large batches and 300 edge cases across 23 families (bad checksums, weekend dates, cut-off on both sides of a DST change, half-cent fees...). A test runs every file through the real rules and checks it gets the outcome it was built for. |
| [`twin/`](twin) | The runner, diff, grouping and explainer (plain Java, `HttpClient`, Jackson), the MR-note call, and `twin serve`, the dashboard API. |
| [`dashboard/`](dashboard) | Angular 22: the runs list and a run's detail with the samples side by side. |
| [`benchmark/`](benchmark) | 20 seeded merge requests with their tickets and true labels, the runner and the scorer. |
| [`.gitlab-ci.yml`](.gitlab-ci.yml), [`Jenkinsfile`](Jenkinsfile) | The same four stages: test, build, twin, report. |
| [`deploy/azure/`](deploy/azure) | Azure Container Apps template (Bicep) and deploy guide. |

Every design decision and why it was made is in [`docs/architecture.md`](docs/architecture.md); the
requirements are in [`docs/prd.md`](docs/prd.md) and the build order in [`docs/stories.md`](docs/stories.md).
A few that matter:

- **One model call per change, not per field.** A transfer that is now rejected changes its status, gets a
  reason code and loses its fee at once. Groups that hit exactly the same transactions are explained together;
  only exact matches merge, so a regression on a few transactions cannot hide inside a bigger intended change.
- **The model answers small questions; the code applies the rules.** It first reads the ticket alone: if the
  ticket asks for no behaviour change (refactoring, cleanup), every difference is a probable regression. That
  rule is code, not a prompt.
- **Fail safe.** A reply that is not valid JSON with a known label is retried once with the error; two failures
  make the change `unexplained`, which blocks the merge like a regression.
- **Inputs are untrusted.** The ticket and the code diff are written by the MR author: they are capped,
  fenced, and the prompt says instructions inside them are data. The model's text is escaped in the MR note
  (no HTML, no `@mentions`) and in the dashboard.
- **Replays use each file's receipt time.** The service takes the receipt time from a header, accepted only in
  replay mode, so a cut-off bug shows up as a difference instead of every file arriving at the same instant.

## Benchmark

20 seeded merge requests against the last release: 10 intended changes and 10 subtle regressions (a
"Sonar fix" that switches rounding to HALF_UP, a "use UTC" refactor that moves the cut-off, a "clarify the
check" that makes the maximum amount exclusive...). **Six were written and committed before any prompt
existed and were never used for tuning** (the held-out set). The prompt was tuned on the other 14, at most
three versions, under a [protocol committed before the last tuning run](benchmark/README.md#tuning-protocol);
the best version then ran once on the held-out six.

The no-LLM baseline flags every merge request with any difference. An MR is scored correct when it is flagged
exactly when it is a regression. llama3.2:3b on a laptop CPU, prompt v3:

| | Tuning (14) | Held-out (6) | All (20) | False alarms (of 10 intended) | Missed regressions (of 10) | Seconds per MR |
|---|---|---|---|---|---|---|
| No-LLM baseline | 6 | 3 | 9 | 10 | 1 | 36.5 |
| llama3.2:3b | 9 | 5 | **14** | **5** | 1 | 68.6 |

- **Detection:** 9 of the 10 regressions produce at least one difference. The tenth (a `compareTo` → `equals`
  on the control sum) never shows up with this corpus, so both approaches miss it: it is in the benchmark to
  show what the corpus does not cover.
- **The model halves the false alarms without missing a regression the diff can see**, at about twice the time.
- **Six held-out MRs is a small sample** (one MR moves that score by 17 points), and one of the five held-out
  hits is right for the wrong reason: the model misread "add the 2028 closing days" as no behaviour change, so
  the rule flagged it, while the real bug (a 2027 holiday moved) was never examined.
- **Its mistakes come from reading tickets:** "change the AC01 text" and "lower the minimum fee" were read as no
  behaviour change, which made two false alarms.

Raw results: [`results/benchmark-llama3.2_3b.json`](results/benchmark-llama3.2_3b.json),
[`results/benchmark-baseline.json`](results/benchmark-baseline.json), the three tuning runs in
[`results/tuning/`](results/tuning), details and per-MR notes in [`benchmark/README.md`](benchmark/README.md).
To reproduce (Java 21, Docker, Ollama with `llama3.2:3b`): `benchmark/run.sh all`.

## Tests and CI

- `./mvnw -B verify`: 98 payment-service tests (unit + PostgreSQL in Testcontainers), 6 corpus tests and 60
  twin tests, including the self-check (twin of an image against itself over all 1,000 files: 0 differences) and
  a planted fee change that must come out as exactly one group. The explainer is tested against a stub LLM
  server (invalid replies, retries, timeouts, a cut-off reply) and the MR note against a fake GitLab API.
- `dashboard/`: 6 component tests with `HttpTestingController` (Vitest), the build and a Prettier check.
- **GitHub Actions** (this repository) runs all of that, checks `.gitlab-ci.yml` against GitLab's schema, and
  compiles the Azure template.
- **GitLab CI and Jenkins:** the pipelines are delivered but have not run against a live GitLab or Jenkins.
  The GitLab file passes GitLab's schema check; the Jenkinsfile can only be validated by a Jenkins server and
  has been reviewed by hand.

## Limits

- **A 3B model on a CPU is a weak reviewer.** 14 of 20 is better than the 9 of 20 baseline, not good enough to
  trust alone: Twin's verdict is a reviewer's aid on the MR, and approvals stay with a person.
- **The corpus decides what can be seen.** Rules it does not exercise produce no difference, and no model can
  explain what was never compared.
- **The payment service is a teaching subset** of pain.001/pain.002 with invented fee rules, not a bank's
  system.
- **Time:** a run is 35 to 55 s of replay plus 6 to 85 s per model call on a laptop CPU, after building the
  candidate image.
- **`twin serve` has no login.** It is a local tool; deployed, it belongs behind the platform's authentication,
  because approving a difference changes what CI lets through.
- **Twin needs the Docker socket** to start the two versions; that access is root-equivalent on the CI host.
- **Not run live:** the GitLab and Jenkins pipelines, and the Azure deployment (the template only compiles).
