# Twin: Stories

These are built in this order, one story at a time. A story is **done** when:
- its acceptance criteria pass;
- `mvn -B verify` (or `ng test` / `ng lint` for the dashboard) is green;
- it is committed with a clear message.

`FR`/`NFR` refer to [prd.md](prd.md); `§` refers to [architecture.md](architecture.md).

---

## E1: payment-service (FR1, NFR1, NFR5) · §3

**S1.1 Project skeleton**
Maven parent (Java 21, Spring Boot 3), `payment-service` module, `GET /actuator/health`, Spotless or Checkstyle lint, GitHub Actions running `mvn -B verify`.
- AC: `mvn -B verify` passes locally and on GitHub. The app starts and health returns `UP`.

**S1.2 Parse pain.001**
Records for the supported subset. `XmlMapper` parsing in `POST /payments`.
- AC: a sample file parses into records with the right values, including `BigDecimal` amounts with their exact scale.
- AC: malformed XML returns 400 with a short error.
- Tests: parser unit tests on 3 fixture files; `@WebMvcTest` for the 400.

**S1.3 IBAN validation**
Country length table + mod-97. Input is normalised: spaces removed, upper-cased.
- AC: valid FR/DE/ES/IT/NL/BE/GB IBANs pass. A wrong checksum, wrong length or unknown country fails with `AC01`.
- Tests: parameterised unit tests, including the documented ISO example IBANs.

**S1.4 BIC, currency and amount validation**
- AC: 8- and 11-character BICs pass, and other formats fail with `RC01`.
- AC: currencies outside the allowlist fail with `AM03`.
- AC: amounts ≤ 0, too many decimals for the currency (JPY: 0, others: 2) or above the configured maximum fail with `AM12`.
- Tests: parameterised unit tests on boundary values.

**S1.5 Execution date and cut-off**
Injected `Clock`, holiday list from configuration, `Europe/Paris` cut-off at 16:00.
- AC: past dates, weekends, holidays and dates more than 1 year ahead fail with `DT01`.
- AC: a payment received at 15:59:59 Paris time executes on the same day; at 16:00:00 it moves to the next business day. This holds on both sides of a daylight-saving change.
- AC: the clock can be fixed by the `payment.clock.fixed` property.
- Tests: unit tests with `Clock.fixed`, including the DST boundary.

**S1.6 Fees**
Rules from `payment.fees.*`, rounded `HALF_EVEN` to the currency's minor units.
- AC: EUR normal = 0.00 and EUR `HIGH` = 1.50. Other currencies = 0.15 % with min 5.00 and max 75.00.
- AC: half-cent results round to even (e.g. 12.345 → 12.34, 12.375 → 12.38).
- Tests: parameterised unit tests covering the min, max and rounding boundaries.

**S1.7 Group checks and duplicate files (Postgres)**
Flyway migration `V1__processed_message.sql`. NbOfTxs (`AM18`) and CtrlSum (`AM10`) checks.
- AC: a second file with the same MsgId gets group `RJCT` with `AM05`. A count or sum mismatch rejects the group.
- Tests: an integration test with a `PostgreSQLContainer` (Testcontainers) that posts the same file twice.

**S1.8 pain.002 report**
Writer for the group status (ACCP / RJCT / PART), per-transaction status and reason, fees in `ChrgsInf/Amt`, and `EXEC_DATE=` in `StsRsnInf/AddtlInf`.
- AC: an end-to-end integration test posts a mixed file and checks the pain.002 values with XPath.
- AC: with a fixed clock, posting the same file to a fresh database twice gives byte-identical output, apart from MsgId and CreDtTm.

## E2: corpus (FR2, NFR1) · §4

**S2.1 Generator**
CLI `--seed --count --out`. Valid files plus every edge-case family in §4, and a `manifest.json` with each file's receipt time.
- AC: two runs with seed 42 produce identical files (checked by hash). Different seeds give different files.
- AC: the manifest lists every edge-case family at least 5 times.
- AC: every generated file parses with the S1.2 parser.

## E3: twin diff (FR3, NFR1) · §5

**S3.1 Flatten and normalise**
pain.002 → `path → value` map, plus the configurable list of ignored paths.
- AC: there are unit tests on two small XML documents, and ignored paths never appear in the output.

**S3.2 Diff and group**
- AC: added, removed and changed are detected. Grouping replaces indices with `*` and keeps the count and 3 samples, each with its input context.
- Tests: unit tests on hand-built maps.

**S3.3 Runner with Testcontainers**
Start baseline and candidate, each with Postgres and a fixed clock. Replay the corpus in order, then write `report.json`. Exit codes 0 / 1 / 2.
- AC: **self-check**: twin of an image against itself reports 0 differences on the full corpus.
- AC: twin of the image against a build with a changed fee config reports exactly the fee group.

## E4: Docker and compose · §2, §11

**S4.1 Images**
Multi-stage Dockerfiles for payment-service and twin (Temurin 21 JRE, non-root user, `-Xmx` set).
- AC: images build, run, and pass health checks.

**S4.2 docker compose**
`docker compose up` starts the twin API, the dashboard, Postgres and Ollama. One command runs a demo twin on a seeded MR. (Built in two steps: first payment-service, Ollama and a twin self-check; the dashboard and the seeded-MR demo are added with E6 and E9.)
- AC: the README "one command" works from a clean clone with Docker installed.

## E5: explainer (FR4, NFR2, NFR6) · §6

**S5.1 LLM client**
`HttpClient` + Jackson. OpenAI-compatible chat completions with JSON mode, reply cap and timeout. Configured from environment variables.
- AC: unit tests against a stub HTTP server cover success, a server 500, a timeout, and a reply cut off by the token cap. (Retrying after an invalid reply is the explainer's job: S5.2.)

**S5.2 Prompt and validation**
Capped inputs, delimiters, untrusted-input instruction. Labels are validated, and the confidence is clamped to [0, 1].
- AC: a test proves the prompt never exceeds the size cap, even with a 1 MB diff.
- AC: an invalid reply is retried once with the validation error; after two invalid replies the group is reported as `unexplained`.
- AC: a test proves the benchmark's `expected.json` never reaches the prompt.

**S5.3 Wire it into twin**
- AC: `report.json` carries a label, reason and confidence per group. Approved groups skip the model. `summary.md` is generated.

## E6: benchmark (G4) · §10

**S6.1 Held-out MRs first**
Write the 6 held-out MRs (3 intended, 3 regressions) and commit them **before** S5.2's prompt is tuned.
- AC: the commit date of the held-out MRs comes before any prompt-tuning commit (checkable in git log).

**S6.2 Remaining 14 MRs + runner**
`benchmark/run.sh` builds images, runs twin and scores. Writes `results/benchmark-*.json`.
- AC: every regression MR is a real, plausible bug (rounding mode, timezone, loosened BIC regex, date off-by-one, ...). Every intended MR matches its ticket text.
- AC: one command reproduces `results/`.

**S6.3 No-LLM baseline and report**
- AC: the baseline (every difference = regression) is scored with the same script. The README table is filled from `results/*.json` only.

## E7: GitLab CI (FR5) · §7

**S7.1 .gitlab-ci.yml**
The 4 stages, dind, an Ollama service, and the MR note via API.
- AC: the pipeline YAML is valid (checked with a local linter). The MR-note code is unit-tested against a mocked GitLab API (correct URL, token header, body).
- AC: the job fails when the verdict is regression.

## E8: Jenkinsfile (FR5) · §7

**S8.1 Declarative Jenkinsfile with the same stages**
- AC: the stages and commands match the GitLab ones, and credentials come from the Jenkins credentials store. A short comment explains each stage.

## E9: Angular dashboard (FR6) · §8

**S9.1 Runs list**
- AC: lists runs from `GET /api/runs`. Component test with `HttpTestingController`.

**S9.2 Run detail, side by side**
- AC: shows each group with label, confidence, reason and a samples table. Component test.

**S9.3 Approve**
- AC: the button calls the approve endpoint. A later run marks that group `approved` and skips the model (twin integration test).

## E10: Azure (NFR3) · §9

**S10.1 Bicep + deploy doc**
- AC: `az bicep build` compiles `main.bicep`, and the template contains no secrets. `deploy/azure/README.md` explains the deploy steps and where secrets go.

## E11: README

**S11.1 Final README**
What it does, a one-command demo, the architecture diagram, benchmark results, and limits.
- AC: every number in the README appears in `results/*.json`. The limits section names where the model is worse than the baseline, if anywhere.

---

## Traceability

| Requirement | Stories |
|---|---|
| FR1 payment-service | S1.1–S1.8 |
| FR2 corpus | S2.1 |
| FR3 twin | S3.1–S3.3, S4.1 |
| FR4 explainer | S5.1–S5.3 |
| FR5 CI | S7.1, S8.1 |
| FR6 dashboard | S9.1–S9.3 |
| NFR1 deterministic | S1.5, S1.8, S2.1, S3.3 |
| NFR2 laptop | S5.1, S5.2, §11 |
| NFR3 no secrets | S7.1, S10.1 |
| NFR4 explainable | all (architecture decisions) |
| NFR5 tested | all |
| NFR6 provider-agnostic | S5.1 |
| G4 benchmark | S6.1–S6.3, S11.1 |
