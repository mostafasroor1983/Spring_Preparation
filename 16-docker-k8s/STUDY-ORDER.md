# 16-docker-k8s: study order

> Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand.

Packages under `com.fintech.platform` are numbered in dependency order: a package only builds on lower-numbered packages, so reading them in number order never needs a concept you have not met. Convention and rules: [STUDY-ROADMAP.md](../STUDY-ROADMAP.md).

**Module prerequisites:** [01-boot-foundations](../01-boot-foundations/STUDY-ORDER.md), [14-observability](../14-observability/STUDY-ORDER.md).

## Dependency graph

Arrows point from prerequisite to dependent. Solid: code dependency (import), extracted from the sources. Dashed: concept prerequisite, declared in curriculum.py.

```mermaid
flowchart LR
  subgraph Core["Core"]
    p01_health["01 Health groups and probes"]
    p02_shutdown["02 Graceful shutdown"]
  end
  subgraph Advanced["Advanced"]
    p03_scaling["03 Autoscaling maths (HPA)"]
  end
  p01_health -.-> p02_shutdown
```

## Packages

| # | Package | Title | Introduces | Builds on (code) | Builds on (concept) | Used by | Tests |
|---|---|---|---|---|---|---|---|
| 01 | `p01_health` | Health groups and probes | liveness vs readiness groups, dependency in readiness only | n/a | n/a | `02` | `ProbesTest` |
| 02 | `p02_shutdown` | Graceful shutdown | in-flight draining, preStop + grace period timing | n/a | `01` (readiness flips to refusing traffic during shutdown) | n/a | `GracefulShutdownTest` |
| 03 | `p03_scaling` | Autoscaling maths (HPA) | desired = ceil(current x metric / target), tolerance, stabilisation | n/a | n/a | n/a | `HpaCalculatorTest` |

Module root `com.fintech.platform`: `PlatformApplication`. The root holds only the entry point and wiring: it may use every package, and no package may depend on it.

## Stages and checkpoints

Finish every checkpoint in a stage before starting the next one: the next stage builds on it.

### Stage 1: Core

- [ ] **01 Health groups and probes** (`p01_health`): ProbesTest green; explain why the DB never belongs in liveness.
- [ ] **02 Graceful shutdown** (`p02_shutdown`): GracefulShutdownTest green; ManifestLintTest timing checks green.

### Stage 2: Advanced

- [ ] **03 Autoscaling maths (HPA)** (`p03_scaling`): HpaCalculatorTest green; compute a scale-up by hand.
