# Twin: Architecture

Each decision has a **Why**. If a choice can't be justified in one sentence, it doesn't belong here.

## 1. Big picture

```
                       merge request
                            │
          ┌─────────────────┴──────────────────┐
          │ CI (GitLab CI / Jenkins)            │
          │  test → build images → twin → report│
          └─────────────────┬──────────────────┘
                            │ twin run --baseline img:A --candidate img:B
                            ▼
   ┌──────────────────────────── twin ────────────────────────────┐
   │                                                               │
   │  Testcontainers starts:                                       │
   │   ┌────────────────────┐          ┌────────────────────┐      │
   │   │ payment-service A  │          │ payment-service B  │      │
   │   │ + its Postgres     │          │ + its Postgres     │      │
   │   └─────────▲──────────┘          └──────────▲─────────┘      │
   │             │  same pain.001 files (corpus)  │                │
   │             └──────────────┬─────────────────┘                │
   │                            ▼                                  │
   │   flatten pain.002 → normalise noise → diff → group           │
   │                            │                                  │
   │                            ▼                                  │
   │   explainer: 1 LLM call per group ──► Ollama (llama3.2:3b)    │
   │                            │                                  │
   │                            ▼                                  │
   │   report.json + summary.md  ·  approvals in twin-approvals.json│
   └───────────────┬───────────────────────────┬───────────────────┘
                   │                           │ REST API
                   ▼                           ▼
      MR comment (GitLab API)         dashboard (Angular)
      job fails on regression         review + approve groups
```

## 2. Repository layout

```
twin/
├── pom.xml                  Maven parent (Java 21, Spring Boot 3)
├── payment-service/         the system under test
├── corpus/                  seeded pain.001 generator (CLI)
├── twin/                    runner + diff + explainer + REST API
├── dashboard/               Angular app
├── benchmark/               20 seeded MRs + runner + scoring
├── results/                 benchmark summaries (committed)
├── deploy/azure/            Bicep for Azure Container Apps
├── docker-compose.yml       local demo: twin + dashboard + Postgres + Ollama
├── .gitlab-ci.yml
├── Jenkinsfile
└── .github/workflows/ci.yml build + tests on GitHub
```

**Why a monorepo with a Maven parent:** twin, the corpus and the service evolve together, and one `mvn verify` tests everything. A shared parent keeps the Java and Spring versions in one place.

## 3. payment-service

**API:** `POST /payments`, with `Content-Type: application/xml` (pain.001.001.09). It returns `200` with a pain.002.001.10 body, including when payments are rejected: a rejection is a business result, not an HTTP error. Malformed XML returns `400`.

**Supported pain.001 subset**
- `GrpHdr`: MsgId, CreDtTm, NbOfTxs, CtrlSum.
- `PmtInf`: PmtInfId, ReqdExctnDt, InstrPrty, Dbtr, DbtrAcct IBAN, DbtrAgt BIC.
- `CdtTrfTxInf`: EndToEndId, InstdAmt + Ccy, CdtrAgt BIC, Cdtr, CdtrAcct IBAN, RmtInf.

**Processing pipeline**

| Step | Rule | Reject code |
|---|---|---|
| 1. Parse | Jackson `XmlMapper` → small Java records | HTTP 400 |
| 2. Duplicate | MsgId already processed (Postgres) | group RJCT `AM05` |
| 3. Group header | NbOfTxs = number of transactions | group RJCT `AM18` |
| | CtrlSum = sum of amounts (`BigDecimal`) | group RJCT `AM10` |
| 4. Per transaction | IBAN: country length table + mod-97 = 1 | `AC01` |
| | BIC: `^[A-Z]{4}[A-Z]{2}[A-Z0-9]{2}([A-Z0-9]{3})?$` | `RC01` |
| | Currency in allowlist (EUR, USD, GBP, CHF, JPY) | `AM03` |
| | Amount > 0, scale ≤ currency's minor units, ≤ max amount | `AM12` |
| | Execution date: not past, business day, ≤ 1 year ahead | `DT01` |
| 5. Cut-off | Received after 16:00 **Europe/Paris** on the execution date → next business day | (accepted, date reported) |
| 6. Fees | Rules from `application.yml`, rounded `HALF_EVEN` to minor units | n/a |
| 7. Report | Group status: ACCP (all accepted), RJCT (none), PART (mixed) | n/a |

The report puts the fee in `TxInfAndSts/ChrgsInf/Amt`. The effective execution date goes in `TxInfAndSts/StsRsnInf/AddtlInf` as `EXEC_DATE=yyyy-MM-dd`; a rejected transaction has its reason code in `StsRsnInf/Rsn/Cd` instead. One documented simplification: `ChrgsInf` leaves out the charging agent that the full schema requires.

- **The report is written with StAX (`XMLStreamWriter`), not by serialising records.** The code lists elements in the order they appear in the file, so it reads like the XML, and the same result always gives the same bytes. Only the report's own `MsgId` is random; `CreDtTm` comes from the clock.

Decisions:
- **Jackson `XmlMapper` with hand-written records, not JAXB generated from the XSD.** We use about 20 fields. Records are short, readable and easy to explain, while generated JAXB classes run to thousands of lines nobody reads.
- **`BigDecimal` everywhere, never `double`.** Money must be exact, and `0.1 + 0.2 != 0.3` in binary floating point.
- **`HALF_EVEN` (banker's rounding) for fees.** It avoids the upward bias of `HALF_UP` over many transactions. This makes "rounding mode changed" a realistic regression for the benchmark.
- **The cut-off uses `ZonedDateTime` with an explicit `ZoneId` ("Europe/Paris").** A cut-off computed in the server's default zone (often UTC in containers) is a classic production bug, off by one or two hours depending on daylight saving.
- **Time comes from an injected `java.time.Clock`.** Tests and twin runs fix the clock from configuration (`payment.clock.fixed=2026-03-02T10:00:00Z`). Without that, "today" and the cut-off would change between the two runs, and the diff would be noise.
- **The receipt time is an explicit input to the pipeline.** The controller takes it from the clock, or, in replay mode only (`payment.replay.enabled=true`, set by twin), from an `X-Received-At` header that twin fills from the corpus manifest. *Why:* with one fixed clock every replayed file would be "received" at the same instant, so the corpus's cut-off cases would do nothing and a cut-off regression would produce no difference at all. Outside replay mode the header is refused (400), because a client must never pick its own receipt time to beat the cut-off.
- **Holidays come from a configured list (TARGET2 closing days per year), not a library.** That's a few lines, visible and testable. A computed Easter would add code for little value.
- **Fee rules live in configuration** (`payment.fees.*`):

  | Payment | Fee |
  |---|---|
  | EUR (SEPA) | 0.00 |
  | EUR with `InstrPrty=HIGH` | 1.50 |
  | Other currencies | 0.15 % of the amount, min 5.00 and max 75.00, in the payment currency |

  Changing a fee is a typical ticket, so it should be a config change you can review, not code.
- **Postgres + Flyway, for one table** (`processed_message(msg_id PK, received_at)`). Duplicate-file rejection is a real banking rule, and it needs state that survives restarts. Flyway makes the schema versioned and reviewable.
- **The duplicate check is one statement** (`INSERT ... ON CONFLICT DO NOTHING`, then "was a row inserted?"). A SELECT followed by an INSERT would let two simultaneous copies of a file both pass. Every MsgId received is recorded, even when the file is then rejected, so a corrected file needs a new MsgId.
- **A group rejection (AM05, AM18, AM10) stops processing:** no transfer is checked and the report has no transaction details.
- **A plain layered structure:** `api` (controller, error handling), `xml` (pain.001 reader and pain.002 writer, the only code that knows the XML shape), `domain` (flat records + rules), `store` (repository). Four packages are enough. No hexagonal or ports-and-adapters layer, because there is a single adapter of each kind.
- **XML records mirror the file; domain records are flat.** The rules read `transfer.creditorIban()`, not `tx.creditorAccount().id().iban()`, so they stay short and independent of the XML nesting.

## 4. corpus

`java -jar corpus/target/corpus.jar --seed 42 --count 1000 --out corpus/files` writes one pain.001 per file plus a `manifest.json` listing each file's name, scenario tag, MsgId and receipt time (`receivedAt`, which twin sends as `X-Received-At`). Files are replayed in manifest order.

**Mix** (for 1,000 files)
- 695 valid files: 1–2 batches of 1–10 transfers; EUR 60 %, USD 15 %, GBP 10 %, CHF 10 %, JPY 5 %; amounts skewed towards small values; 15 % urgent batches; 8- and 11-character BICs; receipt times on business days from 2 March to 24 April 2026 (both sides of the 29 March daylight-saving change), 06:00–18:59 UTC, so many same-day files land near the cut-off.
- 5 large files of 500 transfers.
- 300 edge cases, spread evenly over 23 families (13 each), one per rule boundary. Each is a valid two-batch file with one thing broken:

  | Rule | Families |
  |---|---|
  | IBAN | `iban-checksum` (AC01), `iban-length` (AC01), `iban-formatting` (lower case with spaces, accepted) |
  | BIC | `bic-invalid` (RC01), `bic-lengths` (8 and 11 characters mixed, accepted) |
  | Currency | `currency-not-allowed` (AM03) |
  | Amount | `jpy-decimals`, `amount-zero`, `amount-decimals` (AM12); `amount-max` (one cent above: AM12; exactly at it: accepted) |
  | Fees | `half-cent-fee` (every fee is an exact half cent, so the rounding mode decides); `fee-min-max` (3333.33 / 3333.34 / 50000.00 / 50000.01 USD around the fee minimum and maximum) |
  | Date | `weekend-date`, `holiday-date`, `past-date` (DT01); `far-future` (a year and a day: DT01; exactly a year: accepted) |
  | Cut-off | `cutoff-winter-before`, `cutoff-winter-at`, `cutoff-summer-before`, `cutoff-summer-at` (15:59:59 and 16:00:00 Paris, at UTC+1 and UTC+2) |
  | Group | `duplicate-msgid` (AM05), `ctrlsum-mismatch` (AM10), `nboftxs-mismatch` (AM18) |

Decisions:
- **`java.util.Random(seed)`, and no clock or UUID calls in the generator.** Determinism is the whole point: the benchmark must replay the same inputs forever. A test checks two runs give the same SHA-256 for every file.
- **Edge cases target each rule's boundary.** A regression in a rule can only show up in the diff if some input sits on that rule's boundary. The families are designed from the rule table in §3, row by row, and where it matters both sides of the boundary are present (accepted and rejected).
- **A test replays the whole corpus through the real rules**, configured from payment-service's own `application.yml`, and checks each scenario gets the outcome it was designed for. If the corpus and the service drift apart (a new holiday in one place only), the build fails. This test already caught a generator bug: yen amounts above the 1,000,000 maximum in "valid" files.
- **Plain Java with no runtime dependencies**, so `java -jar` works without a fat jar. The manifest is written by hand; every value in it is generated by the program, so nothing needs escaping.
- **Mutable spec classes.** Every scenario is "build a valid file, then change one thing"; a field assignment is the clearest way to write that.
- **Generated, not committed.** About 8 MB of files would bloat the repo; the seed is the artefact.

## 5. twin

One Spring Boot app with two entry points:
- **`twin run`** (CLI, for CI). `--baseline <image> --candidate <image> --corpus <dir> --out <report.json> [--mr-diff <file>] [--ticket <file>]`. Exit code 0 = no probable regression, 1 = probable regression, 2 = error.
- **`twin serve`** (REST API, for the dashboard). `GET /api/runs`, `GET /api/runs/{id}`, `POST /api/runs/{id}/groups/{groupId}/approve`. It also serves the built dashboard, so the demo is one process. *Why the JDK's built-in `HttpServer` and not Spring Boot:* three endpoints over a folder of JSON files; a framework would add more to explain than it saves. Runs are the `report.json` files twin already writes (the folder is the store); an approval appends to `twin-approvals.json`. Ids and file paths from requests are checked to stay inside their folder. There is no login: it is a local tool, and when deployed it sits behind the platform's authentication, because approving a difference changes what CI lets through.

**Run steps**
1. **Start.** Use the Testcontainers library (`GenericContainer` + `PostgreSQLContainer`) to start `baseline + db` and `candidate + db`, both with the same fixed clock. *Why:* Testcontainers already handles ports, readiness checks and cleanup. We use it in tests anyway, so that's one tool instead of hand-written Docker CLI calls.
2. **Replay.** POST every corpus file to both services with Java `HttpClient`, with the file's receipt time from the manifest in `X-Received-At` (both twins run with `payment.replay.enabled=true` and the same fixed clock). Both get files in the same order, so the duplicate-file state evolves identically. A non-200 answer is recorded as a one-field report (`HTTP status → 400`), so a candidate that starts failing shows up as differences instead of crashing the run.
3. **Flatten.** Turn each pain.002 into `path → value`, e.g. `OrgnlPmtInfAndSts[1]/TxInfAndSts[3]/TxSts → RJCT`. *Why:* comparing flat maps is ~20 lines of code, while a tree diff library would be a black box. Paths drop the two outer levels (`Document` and the message element). The elements pain.001/pain.002 define as lists (`PmtInf`, `CdtTrfTxInf`, `OrgnlPmtInfAndSts`, `TxInfAndSts`, `StsRsnInf`) are always indexed, 1-based as in XPath, so a path means the same thing whatever the list length, and `OrgnlPmtInfAndSts[i]/TxInfAndSts[j]` points straight at the input's `PmtInf[i]/CdtTrfTxInf[j]`. Any other repeated element is an error, not a silent overwrite. DTDs and external entities are refused: the files are untrusted input.
4. **Normalise.** Drop configured noisy paths (`GrpHdr/MsgId`, `GrpHdr/CreDtTm`). *Why:* these are generated per response and differ by design. The list is explicit and short, so nothing real is hidden by accident.
5. **Diff.** For each file and path, record `added`, `removed` or `changed` (old → new). An attribute of an element that itself appeared or disappeared is dropped: "the fee is gone" already says "the fee's currency is gone", and keeping it split one change into one group per currency.
6. **Group.** The key is (path with indices replaced by `*`, kind, old value → new value pattern). In the value pattern, numbers and dates are reduced to their shape plus a direction (`<number> → <number> (higher)`, `EXEC_DATE=<date> → EXEC_DATE=<date> (later)`); codes and other text stay as they are (`ACCP → RJCT`). So all fee increases share a group, but a fee *decrease* hiding behind an intended increase gets its own group. The group id is a hash of the key, so it is the same in every run and an approval carries over. For example, 214 differences "`TxInfAndSts[*]/ChrgsInf/Amt` changed" become one group with a count and 3 samples. Each sample includes the input transaction's key fields (amount, currency, priority, date). *Why:* 1,000 raw differences are unreadable and would mean 1,000 LLM calls. Grouping makes both the report and the model's job tractable.
   **Clusters: one change, several fields.** A transfer that is now rejected changes in four places at once: `TxSts` ACCP → RJCT, a reason code appears, the reason text changes, and its fee disappears; the file status often goes ACCP → PART too. Groups whose differences sit on *exactly* the same transactions form one cluster, and a file-level group (`GrpSts`) joins the first cluster that covers all its files. The model gets one call per cluster and sees all its fields together. *Why:* on the benchmark's tuning MRs (08, 10, 16, 18, 19, 20), one change showed up as 5 to 9 groups, so one call per group meant 5 to 9 slow CPU calls, each showing the model only one symptom (a lone "fee removed" is hard to judge; "rejected with AM12, fee removed" is not). *Why exact matches only:* a looser rule ("these transactions are a subset of those") would fold a regression that hits a few transactions into a bigger intended change on the same files, and hide it. A test checks exactly that case.
7. **Approved groups.** Groups listed in `twin-approvals.json` (matched by their stable id) are marked `approved` and skip the model. *Why a file in the repository and not a database:* approving a difference as the new baseline is then a reviewed, versioned change like any other, and CI reads it with no database to run. The dashboard writes the same file.
8. **Explain** the remaining groups (§6). Without `--mr-diff` and `--ticket` no model is asked and every group is a probable regression: that is the no-LLM baseline. Write `report.json` and `summary.md` (the MR comment). Runs are kept as files in `results/runs/`, which the dashboard lists.

`summary.md` treats the model's reasons as untrusted text: table separators are escaped, HTML is neutralised, and `@` gets a zero-width space so the comment can never notify anyone.

**Self-check:** twin of an image against itself must report 0 differences. That's an automated test, and it proves the normalisation is complete.

## 6. explainer (package inside twin)

**Input, per cluster** (one change, §5 step 6; each part is capped, and the total stays under about 2,500 tokens):
- Code diff of the MR: the first 4,000 characters, payment-service source files only.
- Ticket text: first 1,500 characters.
- The cluster's groups: path, kind, count, and samples with their input context (3 for a single group, 1 per group in a cluster, since they are the same transactions), at most 4,000 characters.

**Output (JSON mode):** `{"label": "intended_change|probable_regression", "reason": "...", "confidence": 0.0-1.0}`

**Rules**
- The reply is validated and retried once with the validation error. If it still fails, the group is reported as `unexplained` and counts as a regression for the gate. Failing safe is right for a pipeline gate.
- The reply is capped at 300 tokens, and a server abort counts as a failed attempt. *Why:* small models in JSON mode can loop forever (measured in the ci-triage-bot project).
- The ticket, diff and samples are wrapped in delimiters, and the system prompt says they are data and instructions inside them must be ignored. The model's output only sets a label; it never triggers an action.
- **A plain Java `HttpClient` + Jackson call to an OpenAI-compatible `/v1/chat/completions`**, with `LLM_BASE_URL`, `LLM_MODEL` and `LLM_API_KEY` from the environment. Ollama is the default. *Why not Spring AI:* one HTTP call doesn't need a framework, and this way every line can be explained.

**MR-level verdict:** "probable regression" if any group is `probable_regression` or `unexplained`.

## 7. CI

**Stages, the same in `.gitlab-ci.yml` and the `Jenkinsfile`:**
1. **test:** `mvn -B verify` (unit + Testcontainers integration tests).
2. **build:** build the candidate image from the MR. The baseline image is the latest release tag from the registry (`payment-service:release`).
3. **twin:** generate the corpus (seed 42) and run `twin run`, giving it the MR diff (`git diff $CI_MERGE_REQUEST_DIFF_BASE_SHA`) and the MR description as the ticket.
4. **report:** post `summary.md` as an MR note (`POST /projects/:id/merge_requests/:iid/notes`, with a masked `GITLAB_TOKEN` variable), then fail the job if twin exited with 1.

**How a regression fails the pipeline.** `twin run` exits 0 (no probable regression), 1 (a group is a probable regression or unexplained) or 2 (twin itself broke). The twin stage saves that code instead of failing straight away, so the report stage can post the summary first and *then* fail on 1. *Why:* a red pipeline with no comment would make the reviewer dig through logs. Exit code 2 fails the twin stage at once: no summary is better than a wrong one.

**The MR note** is posted by `twin note --summary results/summary.md`, plain Java `HttpClient` with the token in the `PRIVATE-TOKEN` header. It is unit-tested against a fake GitLab API on a local port: URL, header, JSON body, and an error message that never contains the token.

**What the model may read in CI:** the MR's code diff (`git diff $CI_MERGE_REQUEST_DIFF_BASE_SHA HEAD`) and its title and description as the ticket. Both are written by the MR author, so both are untrusted (§6).

**Checking the pipelines without running them:** `scripts/lint-gitlab-ci.py` validates `.gitlab-ci.yml` against the JSON schema of GitLab's own pipeline editor, and GitHub Actions runs it on every push. There is no equivalent offline check for the `Jenkinsfile`: declarative syntax is validated by a Jenkins server (`jenkins-cli declarative-linter`), so it is reviewed by hand and the README says so.

**GitLab specifics:** Docker-in-Docker (`docker:dind` service) so Testcontainers can start containers, plus an Ollama service container with the model cached.

**Jenkins specifics:** a declarative pipeline, credentials from the Jenkins credentials store, the same shell commands.

**GitHub Actions:** runs only stage 1 (build + tests), because the repo is hosted on GitHub. *Why:* the GitLab and Jenkins pipelines are delivered and their MR-note call is unit-tested against a mocked GitLab API, but they don't run live. The README says so plainly.

## 8. dashboard (Angular)

**Two pages, standalone components, signals, `HttpClient`, no state library** (Angular 22, zoneless):
1. **Runs list** (`GET /api/runs`): run, model, files, differences, label counts, verdict.
2. **Run detail** (`GET /api/runs/{id}`): one section per *change* (a cluster, §5 step 6) with its label, the model's confidence and reason, then each field of the change with a side-by-side samples table (file | baseline value | candidate value | input context). **Approve as the new baseline** approves every field of the change (`POST .../groups/{groupId}/approve` per group) with an optional note; the next run skips the model for it.

*Why no NgRx:* two pages with server state don't need a store, and it would add a concept to explain for no gain.
*Why approve a whole change, not one field:* a reviewer accepts "transfers above 500,000 are now rejected", not "the reason code appeared" separately from "the status changed".

The model's text is shown with Angular interpolation only (never `innerHTML`), so a reason containing HTML is displayed as text; a component test checks it. Component tests use `HttpTestingController` and run on Vitest with jsdom (no browser needed); GitHub Actions runs them with the build and a Prettier check. In development, `ng serve` proxies `/api` to `twin serve` on port 8090 (`proxy.conf.json`); in the image, `twin serve` serves the built files itself.

## 9. Azure (configuration only)

- `deploy/azure/main.bicep` defines a Container Apps environment and two apps: payment-service (internal) and the dashboard (`twin serve`, which serves both the API and the built Angular app, IP-restricted), with Azure Database for PostgreSQL Flexible Server referenced by connection string and an Azure Files share for runs and approvals. It is compiled with `az bicep build` in GitHub Actions; it is not deployed. Steps and secrets: `deploy/azure/README.md`.
- Secrets are Key Vault references or Container Apps secrets, set at deploy time, never in the repo.
- *Why Container Apps over App Service:* we ship containers already, and Container Apps runs them directly, with scale-to-zero on the free tier.
- Ollama is not deployed to Azure. The explainer points at any OpenAI-compatible endpoint by configuration. That's documented, not implemented.

## 10. Benchmark

```
benchmark/mrs/NN-short-name/
├── change.patch     a real code change to payment-service
├── ticket.md        2–5 lines, like a real ticket
└── expected.json    {"label": "intended_change|regression", "heldout": true|false,
                      "rule": "fees|rounding|cutoff|bic|..."}
```

**20 MRs:** 10 intended changes and 10 subtle regressions. 6 are held out (3 intended, 3 regressions), committed before the explainer prompt is written and never used while tuning it.

**Runner:** `benchmark/run.sh` builds the baseline image once. Then, per MR, it applies the patch on a temp copy, builds the candidate image, runs `twin run`, and collects the verdict and timing. It writes `results/benchmark-<model>.json` and `results/benchmark-baseline.json`.

**Scoring:** the metrics defined in the PRD §6, reported for the tuned set, the held-out set and overall.

## 11. Resource budget (8 GB WSL)

| Process | Memory |
|---|---|
| 2 × payment-service (`-Xmx256m`) | ~700 MB |
| 2 × Postgres (alpine) | ~200 MB |
| twin (`-Xmx384m`) | ~500 MB |
| Ollama + llama3.2:3b | ~3 GB |
| **Total** | **~4.5 GB** |

That fits, but it's tight next to a browser. Raising WSL memory to 12 GB through `.wslconfig` is recommended.

Measured: one payment-service container uses about 215 MB.

## 12. Containers

- **`docker compose up --build` is the whole demo:** it builds payment-service, the same service with benchmark MR 07 applied (`benchmark/Dockerfile.mr`, a fee change), and twin; pulls llama3.2:3b into the Ollama container; runs a self-check and then MR 07 with the model; and serves the dashboard on port 8090. Measured on the 8 GB laptop: the self-check reports 0 differences, MR 07 reports 2,551 fee differences in 1 group, labelled intended (verdict pass). Approving in the dashboard writes the repository's `twin-approvals.json`.
- **Multi-stage Dockerfiles** (`payment-service/Dockerfile`, `twin/Dockerfile`, built from the repository root). The twin image also builds the dashboard in a Node stage, so `twin serve` can serve it. The JDK stage builds with the Maven wrapper, so a clean clone needs only Docker. Dependencies are downloaded in their own layer, reused until a pom changes. The runtime stage is a JRE, the jar, and a non-root user.
- **twin runs its twins as sibling containers** through the mounted Docker socket (Testcontainers inside a container). Two settings make that work everywhere: `TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal`, with `host.docker.internal:host-gateway` in `extra_hosts`, because from inside a container the default bridge gateway does not reach published ports on Docker Desktop.
- **The twin container runs as root in compose.** Access to the Docker socket is root-equivalent on the host whatever the user inside the container, and the socket's group id differs from machine to machine. Running as root is the honest setting here; the image itself defaults to a non-root user. At the end it hands `results/runs` back to the host user (`TWIN_UID`, default 1000), and the dashboard container runs as that user, so the files it writes stay yours.
- **The demo database password** in `docker-compose.yml` is a placeholder for a database that is never published outside the compose network (`PAYMENT_DB_PASSWORD` overrides it). Real deployments take credentials from the environment (§9).
- **Integration tests build a lighter image** straight from the `-exec.jar` that Maven just built (Testcontainers `ImageFromDockerfile`), so `mvn verify` does not compile the service a second time inside Docker.
