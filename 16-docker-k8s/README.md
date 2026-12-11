# 16 Docker + Kubernetes: probes, graceful shutdown, HPA

**Package:** `com.fintech.platform` · **Run:** `mvn -q test -pl 16-docker-k8s` · Image: `docker build -f 16-docker-k8s/docker/Dockerfile .` or `mvn -pl 16-docker-k8s spring-boot:build-image`

**Study order (dependency-numbered packages, stages, checkpoints):** [STUDY-ORDER.md](STUDY-ORDER.md) · **Misconceptions and advanced topics:** [MISCONCEPTIONS.md](MISCONCEPTIONS.md) · **Deep-dive study guide:** [INTERVIEW-GUIDE.md](INTERVIEW-GUIDE.md) (concepts, code map, pitfalls, graded interview Q&A, drills).

| Artifact | Purpose | Verified by |
|---|---|---|
| `application.yml` | probe groups (liveness = `livenessState` only, readiness = `readinessState` + PSP), graceful shutdown, separate management port | `ProbesTest`, `GracefulShutdownTest` |
| `PspHealthIndicator` | critical dependency in readiness only | downstream outage => 503 readiness, 200 liveness |
| `docker/Dockerfile` | multi-stage, layered jar, JRE, non-root UID, container-aware heap, exit on OOM | `ManifestLintTest.dockerfile...` |
| `k8s/deployment.yaml` | startup/liveness/readiness probes, requests/limits, security context, preStop, rolling update, zone spread | `ManifestLintTest` |
| `k8s/hpa.yaml`, `k8s/pdb.yaml` | autoscaling v2 with behaviour policies, disruption budget | `ManifestLintTest`, `HpaCalculatorTest` |

## Probes: the rules

| Probe | Question | Failure action | Include |
|---|---|---|---|
| startup | "Has the JVM finished starting?" | keep waiting, then restart | liveness group |
| liveness | "Is this process wedged beyond repair?" | **restart container** | internal state only (`livenessState`) |
| readiness | "Can I serve a request right now?" | **remove from Service endpoints** | critical dependencies, warm-up, draining |

Never put the database or a downstream in liveness: a DB blip would restart every pod at once (restart storm) and make recovery slower. Put them in readiness, or in neither if you degrade gracefully.

## Shutdown sequence

1. Pod marked Terminating: endpoints controller and kube-proxy/ingress start removing it (asynchronously!).
2. `preStop` sleep (5 s) keeps serving while routing converges.
3. SIGTERM: Spring publishes `ReadinessState.REFUSING_TRAFFIC`, Tomcat stops accepting, in-flight requests finish (`server.shutdown=graceful`, up to 25 s).
4. SIGKILL at `terminationGracePeriodSeconds` (30). Rule: preStop + shutdown phase <= grace period.

## Trade-offs

| Decision | Notes |
|---|---|
| CPU limits | Limits cause CFS throttling and latency spikes for bursty JVMs (GC, JIT). Common practice: CPU request, no CPU limit; memory request = limit. |
| HPA on CPU vs RPS/queue lag | CPU is easy but lags; RPS or Kafka consumer lag (KEDA) tracks demand better. Cap max replicas to protect shared resources (DB connections). |
| Layered jar vs Buildpacks vs Jib | Dockerfile = full control; `spring-boot:build-image` (Buildpacks) = secure defaults, no Dockerfile; Jib = no Docker daemon. |
| Separate management port | Probes and metrics are not reachable through the public ingress; but a broken main connector is not detected by probes on another port (add a readiness check on the main port if that matters). |

## Interview Q&A

**Q: Readiness flaps during a GC pause, what do you do?** Increase `failureThreshold`/`timeoutSeconds`, fix GC (heap sizing, G1/ZGC), and make sure readiness checks are cheap and cached (not a DB query every 5 s on every pod).

**Q: Why `-XX:MaxRAMPercentage` instead of `-Xmx`?** The JVM reads the cgroup memory limit; a percentage keeps heap proportional when the limit changes. Leave ~25 % for metaspace, threads, direct buffers, code cache.

**Q: How does the HPA compute replicas?** `ceil(current x currentMetric / target)`, ignoring changes within 10 %, clamped to min/max, with scale-down stabilized over a window (default 300 s). Utilization is relative to the CPU *request*.

**Q: How do you do zero-downtime deploys with schema changes?** Rolling update with `maxUnavailable: 0`, readiness gating, graceful shutdown, and backward-compatible (expand/contract) migrations run before the rollout (module 05).

**Q: What is a PDB for?** Voluntary disruptions (node drain, cluster upgrade) respect it; it does not protect against crashes. `minAvailable` must be below replicas or drains hang.
