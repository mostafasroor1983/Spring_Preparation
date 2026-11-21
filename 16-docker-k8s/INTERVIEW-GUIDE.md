# 16 Docker and Kubernetes: Interview Guide

> Multi-stage layered images, JVM in containers, Spring Boot probes (startup, liveness, readiness) and health groups, graceful shutdown, Kubernetes Deployments, resources, security context, HPA maths, PDBs, and manifest linting as tests.
> Code: `com.fintech.platform` · Run: `mvn -q test -pl 16-docker-k8s` · Image: `docker build -f 16-docker-k8s/docker/Dockerfile .` (from the repo root)

---

## 1. The 60-second pitch

Running a payments service on Kubernetes safely depends on four things:

- **Correct probes.** Liveness covers internal state only. Readiness covers critical dependencies, warm-up and draining.
- **Graceful shutdown.** A `preStop` sleep while endpoints converge, Spring's graceful shutdown for in-flight requests, all within `terminationGracePeriodSeconds`.
- **Sane resources.** A memory request equal to the limit, a CPU request with no CPU limit, and heap as a percentage of the container memory.
- **Safe scaling and disruption.** An HPA with stabilisation, a PDB, and zone spread.

The image is multi-stage, layered, runs as non-root, and is minimal. All of these rules are **asserted by tests** that parse the YAML and the Dockerfile.

---

## 2. Core concepts in depth

### 2.1 The image (`docker/Dockerfile`)

```dockerfile
# syntax=docker/dockerfile:1.6
# ---------- build stage ----------
FROM maven:3.9.6-eclipse-temurin-17 AS build
WORKDIR /workspace
COPY . .
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -pl 16-docker-k8s -am package -DskipTests \
 && java -Djarmode=layertools -jar 16-docker-k8s/target/16-docker-k8s-1.0.0.jar extract --destination /layers

# ---------- runtime stage: JRE only, no build tools, no shell needed at runtime ----------
FROM eclipse-temurin:17-jre-jammy
RUN groupadd --system --gid 10001 app && useradd --system --uid 10001 --gid app app
WORKDIR /app
# least-frequently-changing layers first => better cache hits, smaller pushes
COPY --from=build /layers/dependencies/ ./
COPY --from=build /layers/spring-boot-loader/ ./
COPY --from=build /layers/snapshot-dependencies/ ./
COPY --from=build /layers/application/ ./
USER 10001
EXPOSE 8080 8081
# Container-aware heap sizing; exit on OOM so Kubernetes restarts a clean JVM
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError -XX:+UseG1GC"
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
```

| Practice | Why |
|---|---|
| Multi-stage | No JDK, Maven or sources in the runtime image. A smaller attack surface. |
| Layered jar | Dependencies are cached across builds. Pushes contain only the application layer. |
| JRE base, pinned tag (digest in production) | Size and reproducibility |
| Non-root UID 10001 | Container-escape hardening. Required by `runAsNonRoot`. |
| `MaxRAMPercentage=75` | The heap follows the cgroup limit. About 25% is left for metaspace, threads, direct buffers and the code cache. |
| `ExitOnOutOfMemoryError` | Crash and restart, rather than limping along half-broken |
| `.dockerignore` (`**/target/`, `.git/`) | Small build context, no stale artifacts |

**Bugs fixed in this repo:**
1. The Dockerfile used `./mvnw`, which did not exist. It now uses a Maven builder image.
2. Without the Boot parent POM, `spring-boot-maven-plugin` had no `repackage` execution, so the jar had **no Main-Class**. The execution is now bound in the parent's `pluginManagement`.

**Alternatives:** `mvn spring-boot:build-image` (Buildpacks: secure defaults, no Dockerfile) and Jib (no Docker daemon, layering is automatic).

### 2.2 Probes and health groups (`application.yml`, `ProbesTest`)

```yaml
management:
  server.port: 8081                          # probes/metrics not exposed via public ingress
  endpoint.health:
    probes.enabled: true
    group:
      liveness.include:  livenessState
      readiness.include: readinessState, psp  # PspHealthIndicator only here
```

| Probe | Question | On failure | Include |
|---|---|---|---|
| startup | Has the app finished starting? | Keep waiting (other probes disabled), then restart | Liveness group, with a generous `failureThreshold × period` |
| liveness | Is the process irrecoverably broken? | **Restart the container** | Internal state only |
| readiness | Can it take traffic *now*? | **Remove from Service endpoints** | Critical dependencies, warm-up, draining |

| Test | Shows |
|---|---|
| `healthyPodIsLiveAndReady` | Both groups report UP |
| `failureInjection_downstreamOutageMakesPodUnreadyButStillLive` | PSP down: readiness 503, liveness 200 |
| `appCanTakeItselfOutOfRotationOrDeclareItselfBroken` | `AvailabilityChangeEvent.publish(ctx, ReadinessState.REFUSING_TRAFFIC)` or `LivenessState.BROKEN` |

**Never put the DB in liveness.** A DB blip would restart every pod at once, a restart storm, which makes recovery slower. Even in readiness, think twice: if *all* pods go unready, the Service has no endpoints. Sometimes degrading gracefully is better.

### 2.3 Graceful shutdown (`GracefulShutdownTest`)

```
t=0   Pod Terminating → endpoints removal starts (async, propagates to kube-proxy / ingress)
t=0   preStop: sleep 5        ← keep serving while routing converges
t=5   SIGTERM → Spring: readiness REFUSING_TRAFFIC, Tomcat stops accepting,
              in-flight requests complete (server.shutdown=graceful,
              spring.lifecycle.timeout-per-shutdown-phase=25s)
t≤30  SIGKILL (terminationGracePeriodSeconds: 30)
Rule: preStop + shutdown phase ≤ grace period   (ManifestLintTest.shutdownTimingsAreConsistent)
```

`inFlightRequestCompletesDuringShutdown` closes the context while a slow request runs, and the request still completes.

Also drain Kafka consumers (commit offsets), stop schedulers, and finish outbox batches. `SmartLifecycle` phases control the order.

### 2.4 Deployment manifest (`k8s/deployment.yaml`)

| Section | Settings | Rationale |
|---|---|---|
| Strategy | `RollingUpdate`, `maxUnavailable: 0`, `maxSurge: 1` | Never below capacity during deploys |
| Resources | Requests: CPU and memory. Limits: memory = request, **no CPU limit** | CPU limits cause CFS throttling, and JVM GC and JIT bursts become latency spikes. A memory limit = request gives the Guaranteed memory QoS. |
| Security context | `runAsNonRoot`, `readOnlyRootFilesystem`, `allowPrivilegeEscalation: false`, `capabilities.drop: [ALL]`, `seccompProfile: RuntimeDefault` | Pod Security "restricted" |
| Image | Pinned tag or digest, never `latest`. `imagePullPolicy: IfNotPresent`. | Reproducible |
| Spread | `topologySpreadConstraints` across zones | Survive a zone outage |
| Probes | Startup, liveness and readiness on the management port | §2.2 |
| Config and secrets | Env from ConfigMap. Secrets as mounted files or the external-secrets operator. | No secrets in the image |

`ManifestLintTest` checks these with SnakeYAML:
- `deploymentHasAllThreeProbesPointingAtTheActuatorGroups`
- `resourcesSecurityAndImageHygiene`
- `hpaAndPdbProtectAvailability`
- `dockerfileIsMultiStageNonRootAndContainerAware`

### 2.5 HPA maths (`HpaCalculator`, `HpaCalculatorTest`)

```
desired = ceil( current × currentMetric / targetMetric )
  - skip if |ratio − 1| ≤ 0.1 (tolerance)                 toleranceBandAvoidsNoise
  - clamp to [minReplicas, maxReplicas]                    clampedToMinAndMax
  - scale-down: use the HIGHEST recommendation in the
    stabilization window (default 300 s)                   scaleDownStabilizationUsesTheHighestRecentRecommendation
CPU utilisation is relative to the CPU *request*.
```

Example: 4 pods at 90% CPU with a 60% target gives ceil(4 × 90/60) = 6 (`scalesProportionallyToTheMetricRatio`).

- **`behavior`** policies limit the rate, for example scale up at most 100% per 60 s and scale down 1 pod per 60 s.
- **Better signals than CPU:** RPS per pod, or Kafka lag through KEDA.
- **Cap `maxReplicas`** at DB capacity: pods × pool size ≤ the DB's connection limit.

### 2.6 PDB (`k8s/pdb.yaml`)

`minAvailable: 2` (or `maxUnavailable: 1`). This applies to **voluntary** disruptions only (drains, upgrades), not to crashes. `minAvailable` must be below the replica count, or node drains hang forever.

---

## 3. Code map

| File | Concept | Test |
|---|---|---|
| `PspHealthIndicator`, `PspConnectivity` | Readiness-only dependency check | `ProbesTest` |
| `PaymentController` | Slow endpoint for the shutdown test | `GracefulShutdownTest` |
| `HpaCalculator` | HPA algorithm | `HpaCalculatorTest` |
| `docker/Dockerfile`, `.dockerignore` | Image | `ManifestLintTest` + real build |
| `k8s/deployment.yaml`, `service.yaml`, `hpa.yaml`, `pdb.yaml` | Manifests | `ManifestLintTest` |
| `application.yml` | Probes, graceful shutdown, management port | `ProbesTest` |

---

## 4. Pitfalls

1. **Dependencies in liveness.** Restart storms.
2. **No startup probe on a slow-starting JVM.** Liveness kills it during boot, giving `CrashLoopBackOff`.
3. **No `preStop` delay.** A 502 burst on every deploy, because traffic still arrives after SIGTERM.
4. **`-Xmx` equal to the container limit.** The OS OOM-killer strikes (exit code 137) because non-heap memory has nowhere to go.
5. **CPU limits on JVMs.** Throttling, then mysterious p99 spikes.
6. **`latest` tags.** Unreproducible deploys and rollbacks.
7. **Running as root**, and a writable root filesystem.
8. **HPA `maxReplicas` above what the DB can serve.** Scaling makes it worse.
9. **A PDB `minAvailable` equal to replicas.** Drains block.

---

## 5. Interview Q&A

### Fundamentals

**Q1. Liveness vs readiness probe?**
Liveness failure restarts the container: use it for deadlocks or corrupted state. Readiness failure removes the pod from load balancing without restarting it: use it for warm-up, dependency outages and draining.

**Q2. Why multi-stage builds?**
The build tools and sources stay in the builder stage. The runtime image contains only the JRE and the app, so it is smaller, faster to pull, and has fewer CVEs.

**Q3. What is a layered jar?**
Boot splits the jar into layers: dependencies, loader, snapshot dependencies and application. Each is copied as a separate Docker layer, so unchanged dependencies are cached and only the small application layer changes per build.

**Q4. What does `server.shutdown=graceful` do?**
On SIGTERM, the web server stops accepting new requests and waits, up to `spring.lifecycle.timeout-per-shutdown-phase`, for in-flight requests to finish before the context closes.

**Q5. What is an HPA?**
The Horizontal Pod Autoscaler adjusts a Deployment's replica count from metrics (CPU, memory, custom or external), using a proportional formula with tolerance, min/max bounds and stabilisation windows.

### Intermediate

**Q6. How does the JVM behave in a container?**
Since JDK 10, the JVM reads cgroup limits for CPU count and memory. Use `MaxRAMPercentage` (about 75%), not a fixed `-Xmx`. Leave headroom for non-heap memory. Watch `ActiveProcessorCount` when CPU requests are fractional, because it affects GC and pool sizes.

**Q7. Why no CPU limits for JVM services?**
CPU limits use CFS quotas. A JVM bursting for GC or JIT exhausts its quota early in the period and is throttled for the rest of it, which causes latency spikes. Requests already guarantee a fair share. Memory limits are different: memory is incompressible, so set them.

**Q8. Walk through a pod termination.**
1. Kubernetes marks the pod Terminating, and endpoints are removed asynchronously.
2. `preStop` runs (sleep a few seconds).
3. SIGTERM: the app refuses new traffic and drains in-flight requests.
4. If it is still running at `terminationGracePeriodSeconds`, SIGKILL.

Timings must satisfy preStop + drain < grace period.

**Q9. What's a PodDisruptionBudget?**
A limit on how many pods of an app can be voluntarily evicted at once, during drains or upgrades. It guarantees minimum availability during maintenance. It does not prevent crashes.

**Q10. How do you manage secrets on Kubernetes?**
Kubernetes Secrets are base64, not encrypted, unless etcd encryption is enabled. Prefer an external secret manager (Vault, AWS Secrets Manager) via External Secrets Operator or the CSI driver. Mount them as files, scope them with RBAC, rotate them, and never bake them into images or Git.

### Senior

**Q11. Design zero-downtime deployment for a payments API including DB migrations.**
1. Expand/contract migrations, run as a pre-deploy Job (Flyway), backward-compatible with the current version.
2. A rolling update with `maxUnavailable: 0`, readiness gating, and graceful shutdown with `preStop`.
3. A canary with automated analysis (module 18).
4. Kafka consumers drained gracefully.
5. Idempotency keys make client retries safe during any blip.
6. Contract the schema in a later release.

**Q12. Pods get OOMKilled (exit code 137), but the heap looks fine.**
Non-heap memory exceeds the limit: thread stacks (many threads), direct buffers (Netty), metaspace, the code cache, or glibc malloc arenas. Steps:
1. Lower `MaxRAMPercentage`.
2. Enable Native Memory Tracking (`-XX:NativeMemoryTracking=summary`).
3. Cap direct memory, and set `MALLOC_ARENA_MAX=2`.
4. Reduce thread counts, or use virtual threads.
5. Raise the limit if the requirement is real.

**Q13. Choosing HPA metrics for a Kafka consumer service?**
Consumer lag (KEDA's Kafka scaler) or lag per partition, capped at the partition count, since extra consumers sit idle. Add a scale-down stabilisation window to avoid rebalance storms. CPU is a poor proxy for consumer work.

**Q14. How do you harden a pod?**
- A non-root UID, a read-only root filesystem (writable `emptyDir` for `/tmp`), all capabilities dropped, no privilege escalation, and the seccomp RuntimeDefault profile.
- A minimal or distroless base image, image signing (cosign) with admission policies (Kyverno, Gatekeeper).
- Network policies (default deny), a service account token not mounted unless needed, and resource limits.

### Scenario

**Q15. Every deploy causes a spike of 502s for about 3 seconds.**
Traffic arrives at pods that have already received SIGTERM, because endpoint removal is asynchronous. Add a `preStop` sleep (5–10 s), make sure graceful shutdown is enabled, and verify that the ingress or load balancer health checks and deregistration delay are aligned.

**Q16. During a DB outage, all pods restarted repeatedly, and recovery took 15 minutes.**
The DB health check was included in **liveness**. Move it to readiness, or remove it entirely. Liveness must reflect only the process's own health. Add startup probes, and make the app tolerate a missing DB at boot (lazy connection, retries).

**Q17. The HPA scaled to 50 pods, and the database fell over.**
50 pods × a pool of 20 = 1000 connections, beyond the DB's capacity. Fix:
- Cap `maxReplicas` from the DB connection budget.
- Use PgBouncer.
- Lower the per-pod pool.
- Scale on a metric that reflects the real bottleneck.
- Add load shedding (module 12).

---

## 6. Hands-on drills

1. Build and run the image. `curl :8081/actuator/health/readiness`, then make the PSP fail and watch it go 503 while liveness stays 200.
2. Add a startup probe with `failureThreshold: 30` / `periodSeconds: 2` and a lint test for it.
3. Add HPA `behavior` limiting scale-down to 1 pod per minute and assert it in `ManifestLintTest`.
4. Add a `NetworkPolicy` that allows ingress only from the gateway namespace.
