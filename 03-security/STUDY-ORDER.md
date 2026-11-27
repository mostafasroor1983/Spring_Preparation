# 03-security: study order

> Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand.

Packages under `com.fintech.security` are numbered in dependency order: a package only builds on lower-numbered packages, so reading them in number order never needs a concept you have not met. Convention and rules: [STUDY-ROADMAP.md](../STUDY-ROADMAP.md).

**Module prerequisites:** [02-rest-api](../02-rest-api/STUDY-ORDER.md).

## Dependency graph

Arrows point from prerequisite to dependent. Solid: code dependency (import), extracted from the sources. Dashed: concept prerequisite, declared in curriculum.py.

```mermaid
flowchart LR
  subgraph Foundations["Foundations"]
    p01_jwt["01 Tokens: issue, verify, authenticate"]
  end
  subgraph Core["Core"]
    p02_config["02 Filter chains, users and password storage"]
    p03_service["03 Method security and ownership (IDOR)"]
  end
  subgraph Integration["Integration"]
    p04_api["04 Login and protected endpoints"]
  end
  p01_jwt --> p02_config
  p01_jwt --> p04_api
  p03_service --> p04_api
  p02_config -.-> p03_service
```

## Packages

| # | Package | Title | Introduces | Builds on (code) | Builds on (concept) | Used by | Tests |
|---|---|---|---|---|---|---|---|
| 01 | `p01_jwt` | Tokens: issue, verify, authenticate | JJWT signing/verification, clock skew, issuer, OncePerRequestFilter populating SecurityContext | n/a | n/a | `02`, `04` | `JwtServiceTest`, `RbacTest` |
| 02 | `p02_config` | Filter chains, users and password storage | ordered SecurityFilterChains, OAuth2 resource server, X.509/mTLS, DelegatingPasswordEncoder, URL RBAC | `01` | n/a | `03` | n/a |
| 03 | `p03_service` | Method security and ownership (IDOR) | @PreAuthorize with SpEL on method arguments | n/a | `02` (@EnableMethodSecurity is switched on there) | `04` | n/a |
| 04 | `p04_api` | Login and protected endpoints | login without user enumeration, endpoints guarded by both layers | `01`, `03` | n/a | n/a | n/a |

Module root `com.fintech.security`: `SecurityApplication`. The root holds only the entry point and wiring: it may use every package, and no package may depend on it.

## Stages and checkpoints

Finish every checkpoint in a stage before starting the next one: the next stage builds on it.

### Stage 1: Foundations

- [ ] **01 Tokens: issue, verify, authenticate** (`p01_jwt`): JwtServiceTest green; list four ways a JWT is rejected.

### Stage 2: Core

- [ ] **02 Filter chains, users and password storage** (`p02_config`): Draw the filter chain; RbacTest and OAuth2ResourceServerTest green; explain 401 vs 403.
- [ ] **03 Method security and ownership (IDOR)** (`p03_service`): methodSecurityOwnershipCheck green; explain why URL rules cannot prevent IDOR.

### Stage 3: Integration

- [ ] **04 Login and protected endpoints** (`p04_api`): loginIssuesTokenAndRejectsBadPassword green; MtlsTest green.
