# 18 CI/CD: GitHub Actions, JaCoCo gates, canary analysis

**Package:** `com.fintech.cicd` · **Run:** `mvn -q test -pl 18-cicd` · Pipeline: `.github/workflows/ci.yml` (repo root)

**Study order (dependency-numbered packages, stages, checkpoints):** [STUDY-ORDER.md](STUDY-ORDER.md) · **Misconceptions and advanced topics:** [MISCONCEPTIONS.md](MISCONCEPTIONS.md) · **Deep-dive study guide:** [INTERVIEW-GUIDE.md](INTERVIEW-GUIDE.md) (concepts, code map, pitfalls, graded interview Q&A, drills).

| Piece | What it shows | Test |
|---|---|---|
| `.github/workflows/ci.yml` | JDK 17/21 matrix, Maven cache, Docker tests job, gateway job, dependency review, image build + Trivy scan, OIDC, staged deploy with protected production environment | `WorkflowLintTest` |
| JaCoCo gate (this module's `pom.xml`) | `check` bound to `test`: 90 % line, 85 % branch, 100 % branch on `CanaryGate` | the build itself |
| `SemanticVersion` | conventional commits -> next version, SemVer ordering | `SemanticVersionTest` |
| `CanaryGate` | automated canary analysis: error-rate delta, p99 ratio, minimum traffic, zero-tolerance reconciliation breaks | `CanaryGateTest` |

JaCoCo is configured once in the parent POM (`prepare-agent` + `report` for every module, HTML at `target/site/jacoco/index.html`); this module adds the failing gate. Coverage is a floor, not a goal: pair it with mutation testing (PIT) for money logic.

## Pipeline design

```
PR:   build-and-test (17, 21)  ->  integration-docker  ->  gateway   + dependency-review
main: ... -> image (build, Trivy, push by SHA) -> deploy-staging -> [approval] -> deploy-production (canary)
```

- **Fast feedback first**: unit/slice tests without Docker on every push; Docker-based tests in a separate job.
- **Immutable artifacts**: image tagged by commit SHA, the same image promoted through environments (never rebuilt).
- **Security gates**: dependency review on PRs, image scan blocks on HIGH/CRITICAL, least-privilege `permissions`, OIDC federation instead of long-lived cloud keys, secrets only via the secret store.
- **Progressive delivery**: canary with automated analysis and automatic rollback; feature flags decouple deploy from release.
- **Regulated change**: protected environments with required reviewers (four-eyes), audit trail of who approved what, change tickets linked to commits.

## Interview Q&A

**Q: What is the difference between continuous delivery and deployment?** Delivery: every change is releasable, production deploy is a button (approval). Deployment: every green change goes to production automatically. Fintechs often do delivery for core money movement and deployment for everything else.

**Q: How do you roll back a bad release that ran a migration?** You do not roll the schema back: migrations are expand/contract and backward compatible, so the previous app version runs on the new schema. Roll the app back (redeploy the previous image), then fix forward.

**Q: Blue/green vs canary vs rolling?** Rolling: replace pods gradually (cheap, mixed versions). Blue/green: full parallel stack, instant switch and switch-back (2x cost). Canary: small traffic share with metric analysis before ramping (best risk control).

**Q: How do you keep a CI pipeline fast?** Cache dependencies, parallel jobs, split slow tests, run only affected modules (`-pl ... -am`), reuse Testcontainers, avoid context churn in Spring tests.

**Q: What should block a merge?** Failing tests, coverage gate, critical vulnerabilities, contract test failures, lint/format, missing approvals. Flaky tests are quarantined and fixed, not retried forever.
