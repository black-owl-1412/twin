# Twin

**Twin finds what a merge request changed in a payment service's behaviour, and asks a local AI model whether
the ticket asked for it.** Changes nobody asked for are flagged as probable regressions, and the merge is
blocked until a person looks.

## An example

A developer opens a merge request with the ticket *"Rewrite the maximum amount check so each condition reads on
its own line. No behaviour change."* The code looks equivalent and the unit tests pass.

Twin sends the same 1,000 payment files to the current release and to the merge request and compares the
answers. It finds that **13 payments of exactly 1,000,000.00 (the maximum allowed amount) used to be accepted and
are now rejected**: the rewrite turned `amount <= max` into `amount < max`. The ticket promised no behaviour
change, so Twin labels it a **probable regression**, posts that on the merge request, and fails the pipeline.

<img src="docs/images/regression.png" alt="Twin dashboard: the max-amount rewrite flagged as a probable regression, with the payments that are now rejected" width="820">

When a change *was* asked for, for example *"urgent CHF transfers pay a 5.00 surcharge"*, Twin sees the higher
fees, recognises them as what the ticket describes, and lets the merge through
([screenshot](docs/images/intended.png)). A reviewer can also accept a difference as the new expected behaviour
with one click; later runs then skip it.

## Does the AI help? Measured on 20 merge requests

20 seeded merge requests: 10 that change behaviour on purpose and 10 that hide a subtle bug. The comparison is
against the same pipeline with no AI, which treats every difference as a bug.

| | Right verdicts (of 20) | False alarms on intended changes (of 10) | Bugs missed (of 10) | Time per merge request |
|---|---|---|---|---|
| No AI (every difference is a bug) | 9 | 10 | 1 | 37 s |
| **Twin with llama3.2:3b** | **14** | **5** | 1 | 69 s |

The model halves the false alarms without missing a bug that the comparison can see, at about twice the time,
on a laptop CPU. It is far from perfect: [the limits](#limits) and [how the benchmark was kept
honest](#benchmark) are below.

## Try it

```bash
docker compose up --build
```

Open **http://localhost:8090** when the build is done. Compose builds the payment service, builds a second copy
with one example merge request applied (a fee increase), downloads the `llama3.2:3b` model (about 2 GB, once),
runs Twin on that merge request, and starts the dashboard shown above.

Needs Docker with Compose and about 8 GB of memory. Everything runs on your machine: no API key, no paid
service. The first run takes a while (image builds and the model download).

## How it works

Three words used throughout:

- **Payment file (pain.001):** the file a company sends its bank to order transfers. ISO 20022 is the standard
  banks use for these messages.
- **Status report (pain.002):** the bank's answer, with each transfer accepted or rejected, a reason code (such as
  `AM12`, invalid amount), the execution date and the fee.
- **Last release / merge request:** the version of the payment service running today, and the proposed new
  version.

```mermaid
flowchart LR
    MR["Merge request<br/>(code change + ticket)"] --> Build["Build the merge<br/>request's version"]
    Release["Last release"] --> Run
    Build --> Run
    subgraph Run["twin run"]
        direction TB
        Replay["1. Send the same 1,000 payment files<br/>to both versions"]
        Diff["2. Compare the two status reports<br/>field by field; group the differences<br/>into changes"]
        Explain["3. Ask the local model about each change:<br/>did the ticket ask for this?"]
        Replay --> Diff --> Explain
    end
    Run --> Note["4. Comment on the merge request;<br/>fail the pipeline on a probable regression"]
    Run --> Dash["Dashboard: look at the examples,<br/>approve a change as expected"]
```

1. **Replay.** Both versions start in containers, each with its own database, and receive the same 1,000
   generated payment files: 695 normal ones, 5 large batches and 300 edge cases (bad account numbers, weekend
   dates, payments just before and after the 16:00 cut-off, amounts exactly at the limit...).
2. **Compare.** Each status report is flattened to `field → value` and compared. Thousands of individual
   differences are grouped into a handful of **changes**: "the fee went up on 255 transfers" is one change, and
   so is "these 13 transfers are now rejected", even though a rejection changes four fields at once. This part is
   plain code, deterministic and tested.
3. **Explain.** The model sees the ticket, the code change and a few real examples of each change. It first says
   whether the ticket asks for any behaviour change at all; if not ("refactoring", "cleanup"), every change is a
   probable regression, a rule the code applies. Otherwise it labels each change. **The model never decides what
   is compared, only how a difference is labelled**, and its answer is checked: an invalid answer is retried
   once, and a second failure blocks the merge.
4. **Report.** A summary is posted on the merge request through the GitLab API, and the job fails if any change
   is a probable regression. The dashboard shows each change with real examples; approving one records it in
   `twin-approvals.json`, a file in the repository, so accepting new behaviour is itself a reviewed change.

Every design decision and why it was made is in [`docs/architecture.md`](docs/architecture.md). Some that
matter:

- **The ticket and code are untrusted.** They are written by whoever opens the merge request, so they are capped
  in size and fenced off, and the prompt tells the model that instructions inside them are data. The model's text
  is escaped wherever it is shown (no HTML, no `@mentions` in the merge request comment).
- **Only exact matches are merged into one change.** A bug that hits a few transactions must not hide inside a
  bigger, intended change on the same files.
- **Replays keep each file's original arrival time**, so a bug in the 16:00 cut-off shows up as a difference
  instead of every file arriving at the same instant. The service accepts that time only in a replay mode, so a
  real client cannot pick its own arrival time to beat the cut-off.

## Benchmark

The 20 merge requests are in [`benchmark/mrs/`](benchmark/mrs), each with its code change, its ticket and the
true answer. The bugs look harmless on purpose: a "Sonar fix" that switches rounding to HALF_UP, a "use UTC"
cleanup that moves the cut-off by one or two hours depending on the season, a "remove duplicate code" that stops cleaning up account numbers.

How it was kept honest:

- **Six merge requests were written and committed before any prompt existed**, and never used to improve the
  prompt (the held-out set). The prompt was tuned on the other 14 only.
- At most three prompt versions, under a [protocol committed before the last tuning
  run](benchmark/README.md#tuning-protocol). The best version then ran **once** on the held-out six.
- Only the scorer reads the true answers; a test checks they can never reach the prompt.

| | Tuning set (14) | Held-out set (6) | All (20) |
|---|---|---|---|
| No AI | 6 right | 3 right | 9 right |
| Twin with llama3.2:3b | 9 right | 5 right | 14 right |

What the numbers do not show:

- **Six held-out merge requests is a small sample:** one merge request moves that score by 17 points.
- **One held-out hit is right for the wrong reason.** The model read "add the 2028 bank holidays" as no behaviour
  change, so the rule flagged it, while the real bug (a 2027 holiday that moved) was never examined.
- **Its mistakes come from reading tickets:** "change the text of a rejection message" and "lower the minimum
  fee" were read as no behaviour change, which caused two false alarms.
- **One bug is invisible to both** (a `compareTo` → `equals` on a control sum): the 1,000 files never trigger
  it. It is in the benchmark on purpose, to show that the generated files decide what can be caught.

Raw results: [`results/`](results); per-merge-request details and the three tuning runs:
[`benchmark/README.md`](benchmark/README.md). To reproduce (Java 21, Docker, Ollama with `llama3.2:3b`):
`benchmark/run.sh all`.

## What's in the repository

| Folder | What it is |
|---|---|
| [`payment-service/`](payment-service) | The service under test: Spring Boot 3, Java 21, PostgreSQL. Reads a payment file and answers with a status report, applying real-world rules: account number (IBAN) checksum, bank code (BIC) format, allowed currencies, amount limits, business days and holidays, a 16:00 Paris cut-off, fees rounded to the cent, duplicate files. |
| [`corpus/`](corpus) | Generates the 1,000 payment files from a seed, so every run uses the same files. A test sends each one through the real rules and checks it gets the outcome it was built for. |
| [`twin/`](twin) | Twin itself: replay, compare, group, explain, the merge request comment, and `twin serve` for the dashboard. Plain Java. |
| [`dashboard/`](dashboard) | Angular dashboard: the list of runs, and each run's changes with examples. |
| [`benchmark/`](benchmark) | The 20 merge requests, the runner and the scorer. |
| [`.gitlab-ci.yml`](.gitlab-ci.yml), [`Jenkinsfile`](Jenkinsfile) | The pipeline: test, build, run Twin, report. Same four stages in both. |
| [`deploy/azure/`](deploy/azure) | Azure Container Apps template and deploy guide. |
| [`docs/`](docs) | Requirements, architecture (with the reason for each decision) and the build plan. |

## Tests and CI

- **Java** (`./mvnw -B verify`): 98 tests for the payment service (with a real PostgreSQL in a container), 6
  for the file generator, 60 for Twin. Two of them run the whole thing: the payment service compared with itself
  must give 0 differences over all 1,000 files, and a planted fee change must come out as exactly one change. The
  AI part is tested against a fake model server (invalid answers, retries, timeouts) and the merge request
  comment against a fake GitLab.
- **Dashboard:** 6 component tests, the production build and a formatting check.
- **GitHub Actions** runs all of the above on every push, checks `.gitlab-ci.yml` against GitLab's official
  schema, and compiles the Azure template.

## Limits

- **A small model on a CPU is a weak reviewer.** 14 right out of 20 beats 9 out of 20, but it is not good enough
  to trust alone. Twin's verdict is an aid for the reviewer, and approving stays with a person.
- **The generated files decide what can be caught.** Rules they never exercise produce no difference, and no
  model can explain what was never compared.
- **The payment service is a teaching example** of the ISO 20022 messages with invented fee rules, not a real
  bank's system.
- **Speed:** a run takes 35 to 55 s to replay the files plus 6 to 85 s per model call on a laptop CPU, after the
  merge request's version is built.
- **Not run for real:** the GitLab and Jenkins pipelines have not run on a live GitLab or Jenkins server (the GitLab
  file passes GitLab's schema check, the Jenkinsfile was reviewed by hand), and the Azure template is compiled but
  not deployed.
- **The dashboard has no login.** It is a local tool; deployed, it must sit behind the platform's sign-in,
  because approving a change decides what the pipeline lets through.
- **Twin needs access to Docker** to start the two versions, which is root-equivalent on the machine running it.
