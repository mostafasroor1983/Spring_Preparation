# 18-cicd: study order

> Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand.

Packages under `com.fintech.cicd` are numbered in dependency order: a package only builds on lower-numbered packages, so reading them in number order never needs a concept you have not met. Convention and rules: [STUDY-ROADMAP.md](../STUDY-ROADMAP.md).

**Module prerequisites:** [16-docker-k8s](../16-docker-k8s/STUDY-ORDER.md), [17-testing](../17-testing/STUDY-ORDER.md).

## Dependency graph

Arrows point from prerequisite to dependent. Solid: code dependency (import), extracted from the sources. Dashed: concept prerequisite, declared in curriculum.py.

```mermaid
flowchart LR
  subgraph Core["Core"]
    p01_versioning["01 Semantic versioning from conventional commits"]
  end
  subgraph Advanced["Advanced"]
    p02_release["02 Automated canary analysis"]
  end
  p01_versioning -.-> p02_release
```

## Packages

| # | Package | Title | Introduces | Builds on (code) | Builds on (concept) | Used by | Tests |
|---|---|---|---|---|---|---|---|
| 01 | `p01_versioning` | Semantic versioning from conventional commits | commit classification, SemVer ordering with pre-releases | n/a | n/a | `02` | `SemanticVersionTest` |
| 02 | `p02_release` | Automated canary analysis | baseline vs canary, error delta, p99 ratio, zero-tolerance reconciliation breaks | n/a | `01` (what is being promoted) | n/a | `CanaryGateTest` |

Module root `com.fintech.cicd`: `CicdApplication`. The root holds only the entry point and wiring: it may use every package, and no package may depend on it.

## Stages and checkpoints

Finish every checkpoint in a stage before starting the next one: the next stage builds on it.

### Stage 1: Core

- [ ] **01 Semantic versioning from conventional commits** (`p01_versioning`): SemanticVersionTest green.

### Stage 2: Advanced

- [ ] **02 Automated canary analysis** (`p02_release`): CanaryGateTest green with the 100% branch-coverage gate; PackageDagTest green.
