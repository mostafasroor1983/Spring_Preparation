# 18 CI/CD: Interview Guide

> GitHub Actions pipeline design (matrix, caching, job split, security gates, OIDC, environments), JaCoCo coverage gates, semantic versioning from conventional commits, automated canary analysis, and progressive delivery in regulated environments.
> Code: `com.fintech.cicd` · Run: `mvn -q test -pl 18-cicd` · Pipeline: `.github/workflows/ci.yml`

---

## 1. The 60-second pitch

The pipeline has three parts:

- **Fast feedback on every PR:** unit and slice tests on JDK 17 and 21, Docker tests and gateway tests in parallel jobs, and a dependency review.
- **On `main`:** build **one immutable image** tagged by commit SHA, scan it (Trivy blocks HIGH and CRITICAL findings), and promote that **same** image through staging and then production.
- **Production gating:** required approvers (four-eyes for regulated change) and a **canary** analysed automatically. Rollback triggers on error-rate delta, p99 ratio, or **any** reconciliation break.

Coverage gates, version bumps and canary decisions are code with tests.

---

## 2. Core concepts in depth

### 2.1 Pipeline shape (`.github/workflows/ci.yml`)

```
on: pull_request, push(main)
permissions: contents: read            # least privilege by default

PR:    build-and-test [matrix: jdk 17, 21]  (mvn -B verify, cache ~/.m2)
         ├─ integration-docker   (mvn test -Ptestcontainers -pl 06,09,11,17)
         ├─ gateway              (mvn test -Pgateway -pl 13)
         └─ dependency-review    (blocks vulnerable / disallowed-license deps)
main:  image (build → Trivy scan → push :${{ github.sha }})
         → deploy-staging (environment: staging)
         → deploy-production (environment: production, required reviewers, canary)
```

`WorkflowLintTest` parses the YAML and asserts:
- the gates exist and run in order (`pipelineHasTheExpectedGatesAndOrdering`)
- every action is pinned to a version and there are no inline secrets (`everyJobHasPinnedActionVersionsAndNoInlineSecrets`)

### 2.2 Security in the pipeline

| Control | Why |
|---|---|
| `permissions:` minimal per job | A compromised step cannot push code or packages |
| Actions pinned (tag, or better, a commit SHA) | Supply-chain safety. A moved tag cannot inject code. |
| OIDC federation to the cloud (`id-token: write`) | No long-lived cloud keys stored in GitHub |
| Secrets only from the secret store or environment secrets | Never echoed. Masked in logs. |
| Dependency review, plus Dependabot or Renovate | Known CVEs and licence policy |
| Image scan (Trivy or Grype), SBOM (Syft), signing (cosign) | Provenance (SLSA). The admission controller verifies signatures. |
| Protected branches, required reviews, signed commits | Change control |
| Environments with required reviewers | Four-eyes approval for production (SOX, PCI DSS, bank regulators) |

### 2.3 Coverage gate (JaCoCo)

- The parent POM binds `prepare-agent` + `report` for every module (HTML at `target/site/jacoco/index.html`).
- This module adds a **failing** `check`: 90% line, 85% branch, and **100% branch on `CanaryGate`**, because release-safety code gets the strictest rule.
- **Coverage is a floor, not a goal.** It shows what is *not* tested. Pair it with mutation testing (PIT) for money logic. Don't game it: excluding classes and asserting nothing defeats the purpose.

### 2.4 Semantic versioning (`SemanticVersion`)

| Commit (Conventional Commits) | Bump |
|---|---|
| `fix: ...` | PATCH 1.4.2 → 1.4.3 |
| `feat: ...` | MINOR 1.4.2 → 1.5.0 |
| `feat!: ...` or a `BREAKING CHANGE:` footer | MAJOR 1.4.2 → 2.0.0 |
| `chore:`, `docs:`, `test:` | none |

| Test | Shows |
|---|---|
| `classifiesConventionalCommits` | Commit classification |
| `bumpsAndPrints` | Version bump and printing |
| `ordersAccordingToSemverIncludingPreReleases` | `1.0.0-alpha < 1.0.0-alpha.1 < 1.0.0-beta < 1.0.0-rc.1 < 1.0.0`, with numeric identifiers compared numerically |
| `rejectsGarbage` | Invalid versions are rejected |

For services, the version mostly matters for traceability. The image SHA is the deploy identity. For libraries and APIs, SemVer is a promise to consumers.

### 2.5 Automated canary analysis (`CanaryGate`)

```
inputs: baseline{requests, errors, p99}, canary{requests, errors, p99, reconciliationBreaks}
1. canary.reconciliationBreaks > 0                → ROLLBACK  (money correctness: zero tolerance)
2. canary.requests < minRequests                  → WAIT      (not enough evidence)
3. canary.errorRate − baseline.errorRate > maxDelta → ROLLBACK
4. baseline.p99 == 0 ? guard : canary.p99 / baseline.p99 > maxRatio → ROLLBACK
5. otherwise                                       → PROMOTE
```

| Test | Shows |
|---|---|
| `healthyCanaryIsPromoted` | Promotion when everything is healthy |
| `failureInjection_errorRegressionRollsBack` | Rollback on an error regression |
| `failureInjection_latencyRegressionRollsBack` | Rollback on a latency regression |
| `failureInjection_anyReconciliationBreakRollsBackImmediately` | Immediate rollback on any reconciliation break |
| `notEnoughTrafficWaits` | Wait while traffic is too low |
| `zeroBaselineLatencyDoesNotDivideByZero` | Edge-case guard |

- **Compare the canary with a baseline running at the same time,** not with yesterday. That controls for traffic mix and time of day.
- **Tools:** Argo Rollouts and Flagger (analysis templates over Prometheus), Spinnaker with Kayenta.

### 2.6 Deployment strategies

| Strategy | How | Pros | Cons |
|---|---|---|---|
| Rolling | Replace pods gradually | Cheap, default | Mixed versions, slow rollback |
| Blue/green | A full parallel stack with an instant switch | Instant rollback, clean cut | 2× resources. DB must serve both versions. |
| Canary | Small traffic share plus analysis, then ramp | Best risk control | Needs good metrics and traffic splitting |
| Feature flags | Deploy dark, release by flag | Decouples deploy from release, targeted rollout | Flag debt. Test both paths. |
| Shadow / dark launch | Mirror traffic, discard responses | Zero user impact | Side effects must be disabled. Cost. |

### 2.7 Database changes in CD

- Expand/contract migrations, run before the rollout (module 05). The previous app version must work with the new schema, so **app rollback never needs schema rollback**.
- Contract (drop) in a later release, once nothing reads the old columns.

---

## 3. Code map

| Artifact | Concept | Test |
|---|---|---|
| `.github/workflows/ci.yml` | Pipeline | `WorkflowLintTest` |
| `18-cicd/pom.xml` | JaCoCo `check` gate | the build itself |
| `SemanticVersion` | Conventional commits, SemVer ordering | `SemanticVersionTest` |
| `CanaryGate` | Automated canary analysis | `CanaryGateTest` |

---

## 4. Pitfalls

1. **Rebuilding the artifact per environment.** What you tested is not what you ship.
2. **`latest` tags, unpinned actions,** and `permissions: write-all`.
3. **Long-lived cloud keys in CI secrets.** Use OIDC.
4. **Retrying flaky tests forever.** Real races get hidden.
5. **Coverage targets as goals.** Teams write assertion-free tests.
6. **A canary without a concurrent baseline,** or without minimum traffic. Decisions on noise.
7. **Schema migrations that break the previous app version.** Rollback becomes impossible.
8. **Manual production steps without an audit trail** in regulated environments.

---

## 5. Interview Q&A

### Fundamentals

**Q1. CI vs continuous delivery vs continuous deployment?**
CI merges and verifies changes frequently with automated builds and tests. Continuous delivery keeps every change releasable, with a production deploy one approval away. Continuous deployment releases every green change automatically.

**Q2. What should run on every pull request?**
Compile, unit and slice tests, static analysis and formatting, the coverage gate, dependency vulnerability and licence review, and contract tests. Slower integration tests run in parallel jobs. Everything must be required for merge.

**Q3. Why build once and promote?**
The artifact verified in staging is byte-for-byte what reaches production. Rebuilding risks different dependencies or base images and breaks traceability. Tag images by commit SHA.

**Q4. What is a canary release?**
Routing a small percentage of production traffic to the new version, comparing its metrics with the current version, and then ramping up or rolling back automatically.

**Q5. What does SemVer encode?**
MAJOR for incompatible API changes, MINOR for backward-compatible features, PATCH for backward-compatible fixes. Pre-release tags (`-rc.1`) sort before the release.

### Intermediate

**Q6. How do you secure a GitHub Actions pipeline?**
- Least-privilege `permissions`, and actions pinned to SHAs.
- OIDC instead of static cloud keys, and environment-scoped secrets with required reviewers.
- `pull_request` (not `pull_request_target`) for untrusted forks.
- Dependency review, plus image scanning, signing and an SBOM.
- Branch protection and CODEOWNERS.

**Q7. How do you keep pipelines fast?**
- Dependency caching, parallel and matrix jobs, and incremental builds (`-pl <module> -am`).
- Test splitting, reused Testcontainers, fewer Spring context restarts.
- Running expensive jobs only when relevant paths change.

**Q8. Rollback strategy when a release included a DB migration?**
Migrations are backward compatible (expand/contract), so you redeploy the previous image while the schema stays. Then fix forward. Never write down-migrations that drop data under pressure.

**Q9. How do feature flags relate to CD?**
They decouple deploying code from releasing behaviour. Merge to trunk continuously behind flags, roll out to segments, and kill-switch instantly. Manage flag lifecycle to avoid debt, and test both states.

**Q10. What metrics decide a canary?**
- Error rate delta against a concurrent baseline, and latency ratios (p99).
- Saturation.
- **Business metrics:** payment success rate, and reconciliation breaks, which should be zero tolerance.

Require minimum traffic for statistical significance, and run long enough to cover the key flows.

### Senior

**Q11. Design CD for a regulated bank's payment service.**
- Trunk-based development, with PR reviews by CODEOWNERS and signed commits.
- A pipeline producing an image, an SBOM, signatures and provenance (SLSA level 3).
- Automated tests, and change tickets created automatically from commits.
- Staging with production-like data (masked).
- Production through a protected environment with four-eyes approval, recorded for audit.
- An Argo Rollouts canary with automated analysis on technical and business SLIs, and auto-rollback.
- Change freeze windows, segregation of duties (no self-approval), and all evidence retained for auditors.

**Q12. How do you measure delivery performance?**
The DORA metrics: deployment frequency, lead time for changes, change failure rate, and time to restore service. Track them per team. Improve through smaller batches, automation and fast rollback, not by gaming the numbers.

**Q13. How do you handle flaky tests at scale?**
- Detect them: rerun to find them, and track a flake rate per test.
- Quarantine them automatically (non-blocking, with an owner and SLA).
- Fix root causes: time, ordering, shared state, async waits, environment.
- Never use blanket retries on the whole suite. They mask real concurrency bugs, the ones that cost money.

**Q14. Monorepo vs polyrepo CI for 30 services?**
- **Monorepo:** atomic cross-service changes and shared tooling, but it needs affected-only builds (path filters, Bazel or Gradle build cache) to stay fast.
- **Polyrepo:** independent pipelines and simpler ownership, but cross-repo changes and dependency drift are harder.

Either way, use shared reusable workflows and consistent quality gates.

### Scenario

**Q15. A canary showed fine HTTP metrics, but reconciliation found mismatched ledger entries an hour later.**
Add business-correctness SLIs to the canary analysis: real-time reconciliation checks, posting balance checks, and comparisons of payment success rate. Treat any break as an immediate rollback (as `CanaryGate` does). Extend the canary duration for money paths, and use shadow traffic for risky changes.

**Q16. A dependency with a critical CVE is announced. How fast can you ship a fix?**
- Dependabot or Renovate opens the PR and CI validates it.
- With build-once-promote and automated canaries, a patch reaches production within hours.
- Without automation, you have a problem: invest in the pipeline.
- Use the SBOM to know immediately which services are affected.

**Q17. Production deploys need manual SSH steps that someone forgot.**
Codify everything in the pipeline: infrastructure as code (Terraform), GitOps (Argo CD) for desired state, migrations as Jobs, and no human access to production except break-glass with audit. A forgotten step is a design flaw, not a people problem.

---

## 6. Hands-on drills

1. Add PIT to `18-cicd` and a mutation score threshold to the build.
2. Add a canary rule: WAIT if the canary has run for less than 10 minutes, regardless of traffic.
3. Extend `WorkflowLintTest` to require actions pinned to full commit SHAs.
4. Generate a CHANGELOG from conventional commits using `SemanticVersion`.
