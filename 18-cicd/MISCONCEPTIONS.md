# 18 CI/CD: Misconceptions and Advanced Topics

> Pipelines, artifacts, versioning, progressive delivery and architecture gates: what people assume, why it fails, a minimal fix, and the test that proves it.
> Companion docs: [README](README.md) · [INTERVIEW-GUIDE](INTERVIEW-GUIDE.md) · [STUDY-ORDER](STUDY-ORDER.md)

Each entry: **Myth**, then why it fails, a minimal example (wrong, then right), the rule, and the test that proves it.

---

## Misconceptions

### M1. "Pinning actions to a version tag like `@v4` is pinned."

**Why it fails.** Tags are mutable. Whoever controls the action repository can move `v4` to new code, which then runs in your pipeline with your secrets. That is a supply-chain attack.

```yaml
- uses: actions/checkout@v4                                              # Wrong: a moving target
- uses: actions/checkout@11d5960a326750d5838078e36cf38b85af677262 # v4.4.0   # Right: an immutable commit
```

**Rule.** Pin to full commit SHAs, let Dependabot bump them, and use least-privilege `permissions`.

**Proven by:** `WorkflowLintTest.everyJobHasPinnedActionVersionsAndNoInlineSecrets`

### M2. "Rebuild the image for each environment from the same commit."

**Why it fails.** A rebuild resolves base images and dependencies again, so staging tests one artifact and production runs another. "Same commit" is not "same bytes".

**Rule.** Build once, tag with the commit SHA, scan, sign, and **promote** that exact image through every environment.

**Proven by:** `WorkflowLintTest.pipelineHasTheExpectedGatesAndOrdering`

### M3. "A canary is safe if HTTP error rates look fine."

**Why it fails.** Money bugs are often silent at the HTTP layer: every request returns 200, but ledger entries are wrong. Comparing against yesterday instead of a concurrent baseline also mixes up traffic patterns with regressions, and judging with too little traffic is noise.

```java
if (canary.reconciliationBreaks() > 0) return ROLLBACK;          // business correctness: zero tolerance
if (canary.requests() < minRequests) return WAIT;                // not enough evidence yet
if (canary.errorRate() - baseline.errorRate() > maxDelta) return ROLLBACK;
if (baseline.p99() > 0 && canary.p99() / baseline.p99() > maxRatio) return ROLLBACK;
return PROMOTE;
```

**Rule.** Compare the canary with a **concurrent baseline**, on technical *and* business signals, with a minimum amount of traffic.

**Proven by:** `CanaryGateTest.failureInjection_anyReconciliationBreakRollsBackImmediately`, `CanaryGateTest.notEnoughTrafficWaits`, `CanaryGateTest.failureInjection_latencyRegressionRollsBack`, `CanaryGateTest.zeroBaselineLatencyDoesNotDivideByZero`

### M4. "Rollback means rolling back the database migration too."

**Why it fails.** A down-migration under pressure drops data written since the release, and you cannot un-drop it. If the new schema broke the old app, rollback is impossible anyway.

**Rule.** Use expand/contract: every migration is backward-compatible with the previous app version. Rolling back means redeploying the previous image. Contract (drop) in a later release.

**Example (renaming a column in three releases):**
1. Add `new_col`, write both columns, read the old one.
2. Backfill, then read `new_col`.
3. Stop writing the old column, then drop it.

At every step the previous image still works.

### M5. "Versions are just labels; any increasing number works."

**Why it fails.** Consumers of libraries and APIs read version numbers as promises. SemVer ordering is also subtle: `1.0.0-alpha < 1.0.0-alpha.1 < 1.0.0-beta < 1.0.0-rc.1 < 1.0.0`, and numeric identifiers compare numerically (`alpha.10 > alpha.2`).

**Rule.** Derive the bump from conventional commits: `fix` gives a patch, `feat` a minor, `!`/`BREAKING CHANGE` a major. Reject malformed versions.

**Proven by:** `SemanticVersionTest.ordersAccordingToSemverIncludingPreReleases`, `SemanticVersionTest.classifiesConventionalCommits`, `SemanticVersionTest.rejectsGarbage`

### M6. "Architecture rules live in the wiki."

**Why it fails.** A rule nobody runs erodes with the first deadline: a forward package dependency, a cycle, a shared root package. By the time someone notices, the cycle is load-bearing.

```java
// Right: a fitness function in the build. Every package depends only on lower-numbered packages.
assertThat(violations(module)).isEmpty();
// and prove the checker catches violations, or it proves nothing:
assertThat(violations(module(Map.of("p01_a", Set.of("p02_b")), "p01_a", "p02_b"))).singleElement().asString().contains("points forward");
```

**Rule.** Encode architecture rules as tests, and test the checker itself.

**Proven by:** `PackageDagTest.everyModulePackageGraphIsNumberedInDependencyOrder`, `PackageDagTest.checkerRejectsForwardEdgesRootEdgesAncestorEdgesGapsAndUnnumberedPackages`

---

## Advanced topics made clear

### A1. A pipeline in stages, each with a gate

```
PR:    unit+slice tests (JDK 17, 21) ─┬─ Docker integration tests ─┐
                                      ├─ gateway tests             ├─▶ merge
                                      ├─ dependency review         │
                                      └─ generated-docs check ─────┘
main:  build image once (SHA) → scan → staging → [human approval] → canary + automated analysis → 100%
```

Fast feedback first. Expensive checks run in parallel. Every stage consumes the same artifact.

### A2. Delivery strategies compared

| Strategy | Rollback | Cost | Risk control |
|---|---|---|---|
| Rolling | Slow (roll forward or back) | Low | Mixed versions during the rollout |
| Blue/green | Instant switch | 2× resources | All or nothing |
| Canary + analysis | Automatic, early | Low to medium | Best, but needs good metrics |
| Feature flags | Instant, per feature | Flag debt | Decouples deploy from release |

### A3. Coverage gates without gaming

A floor (90% line, 85% branch) catches untested code. A stricter rule on release-safety code (100% branch on `CanaryGate`) protects what matters most. Neither proves assertions are meaningful; that is mutation testing's job.

**Proven by:** `CanaryGateTest.failureInjection_errorRegressionRollsBack`

---

## Takeaway

1. Pin to SHAs, use least privilege, use OIDC not static keys.
2. Build once and promote the same bytes.
3. Canaries compare against a concurrent baseline, including business correctness.
4. Expand/contract migrations: rollback is redeploying an image.
5. Architecture rules are tests, and so is the checker.
