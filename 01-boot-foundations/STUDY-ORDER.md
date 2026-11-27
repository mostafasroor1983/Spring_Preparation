# 01-boot-foundations: study order

> Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand.

Packages under `com.fintech.boot` are numbered in dependency order: a package only builds on lower-numbered packages, so reading them in number order never needs a concept you have not met. Convention and rules: [STUDY-ROADMAP.md](../STUDY-ROADMAP.md).

**Module prerequisites:** none.

## Dependency graph

Arrows point from prerequisite to dependent. Solid: code dependency (import), extracted from the sources. Dashed: concept prerequisite, declared in curriculum.py.

```mermaid
flowchart LR
  subgraph Foundations["Foundations"]
    p01_config["01 Externalised configuration and profiles"]
  end
  subgraph Core["Core"]
    p02_service["02 Consuming configuration in a service"]
  end
  subgraph Advanced["Advanced"]
    p03_autoconfig["03 Writing an auto-configuration (starter)"]
  end
  p01_config --> p02_service
  p01_config -.-> p03_autoconfig
```

## Packages

| # | Package | Title | Introduces | Builds on (code) | Builds on (concept) | Used by | Tests |
|---|---|---|---|---|---|---|---|
| 01 | `p01_config` | Externalised configuration and profiles | validated record @ConfigurationProperties, BigDecimal money binding, profiles, Clock bean | n/a | n/a | `02`, `03` | `DevProfileTest`, `ProdProfileTest`, `TestProfileAndValidationTest` |
| 02 | `p02_service` | Consuming configuration in a service | constructor injection of typed properties, compareTo for money | `01` | n/a | n/a | `DevProfileTest` |
| 03 | `p03_autoconfig` | Writing an auto-configuration (starter) | @AutoConfiguration, AutoConfiguration.imports, @ConditionalOnProperty/@ConditionalOnMissingBean, ApplicationContextRunner | n/a | `01` (binds its own @ConfigurationProperties and is switched by a property) | n/a | `FraudCheckAutoConfigurationTest`, `ProdProfileTest` |

Module root `com.fintech.boot`: `BootFoundationsApplication`. The root holds only the entry point and wiring: it may use every package, and no package may depend on it.

## Stages and checkpoints

Finish every checkpoint in a stage before starting the next one: the next stage builds on it.

### Stage 1: Foundations

- [ ] **01 Externalised configuration and profiles** (`p01_config`): Explain property precedence; break a limit in application.yml and watch TestProfileAndValidationTest fail startup.

### Stage 2: Core

- [ ] **02 Consuming configuration in a service** (`p02_service`): DevProfileTest green; explain why BigDecimal.equals is wrong for limits.

### Stage 3: Advanced

- [ ] **03 Writing an auto-configuration (starter)** (`p03_autoconfig`): FraudCheckAutoConfigurationTest green; explain why @ConditionalOnMissingBean is only reliable in auto-config.
