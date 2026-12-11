# 16 Docker and Kubernetes: Misconceptions and Advanced Topics

> Images, the JVM in containers, probes, shutdown, resources and autoscaling: what people assume, why it fails, a minimal fix, and the test that proves it.
> Companion docs: [README](README.md) · [INTERVIEW-GUIDE](INTERVIEW-GUIDE.md) · [STUDY-ORDER](STUDY-ORDER.md)

Each entry: **Myth**, then why it fails, a minimal example (wrong, then right), the rule, and the test that proves it.

---

## Misconceptions

### M1. "Liveness should check the database: if the DB is down, the pod is unhealthy."

**Why it fails.** A failed liveness probe **restarts** the container. A database blip then restarts *every* pod at once: cold starts, connection storms, slower recovery, and the same database outage on top.

```yaml
liveness.include: livenessState, db              # Wrong: a DB blip causes a restart storm
liveness.include: livenessState                  # Right: "is this process wedged?"
readiness.include: readinessState, psp           # "can I serve right now?": remove from the LB, don't restart
```

**Rule.** Liveness covers internal state only. Dependencies go in readiness, or nowhere if you can degrade gracefully.

**Proven by:** `ProbesTest.failureInjection_downstreamOutageMakesPodUnreadyButStillLive`, `ManifestLintTest.deploymentHasAllThreeProbesPointingAtTheActuatorGroups`

### M2. "On SIGTERM, Kubernetes has already stopped sending traffic."

**Why it fails.** Removing the pod from Service endpoints happens **asynchronously**, at the same time as the SIGTERM. For a few seconds, kube-proxy and ingresses still route new requests to a pod that is shutting down. If the app stops accepting immediately, every deploy produces a burst of 502s.

```yaml
lifecycle.preStop.exec.command: ["sh", "-c", "sleep 5"]   # keep serving while routing converges
server.shutdown: graceful                                  # then finish in-flight requests
spring.lifecycle.timeout-per-shutdown-phase: 25s
terminationGracePeriodSeconds: 30                          # preStop + drain must fit inside
```

**Rule.** preStop delay plus graceful drain must be shorter than the grace period. Test that in-flight requests complete.

**Proven by:** `GracefulShutdownTest.inFlightRequestCompletesDuringShutdown`, `ManifestLintTest.shutdownTimingsAreConsistent`

### M3. "Set `-Xmx` to the container memory limit."

**Why it fails.** The heap is only part of a JVM's memory: metaspace, thread stacks, direct buffers, the code cache and GC structures all live outside it. With `-Xmx = limit`, the process exceeds the limit and the kernel OOM-kills it (exit code 137) while the heap looks fine.

```dockerfile
ENV JAVA_TOOL_OPTIONS="-Xmx1g"                                          # Wrong with a 1 GiB limit
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"   # Right: ~25% headroom
```

**Rule.** Size the heap as a percentage of the cgroup limit, leave headroom, and exit on OOM so Kubernetes restarts a clean JVM.

**Proven by:** `ManifestLintTest.dockerfileIsMultiStageNonRootAndContainerAware`

### M4. "CPU limits protect the cluster, so always set them."

**Why it fails.** CPU limits are enforced by CFS quotas. A JVM that bursts for GC or JIT exhausts its quota early in each 100 ms period and is **throttled** for the rest of it, so p99 latency spikes with no visible cause. Memory is different: it is incompressible, so its limit is essential.

```yaml
resources: { requests: { cpu: 500m, memory: 768Mi }, limits: { memory: 768Mi } }   # Right: no CPU limit
```

**Rule.** Set CPU *requests* (for scheduling and HPA maths) and memory request = limit. Avoid CPU limits for latency-sensitive JVMs.

**Proven by:** `ManifestLintTest.resourcesSecurityAndImageHygiene`

### M5. "More replicas always help under load."

**Why it fails.** Each pod brings its own connection pool: 50 pods × 20 connections is 1000 database connections, beyond what PostgreSQL can serve. Scaling out then makes the outage worse. HPA utilisation is also relative to the CPU **request**, so a wrong request means wrong scaling.

```yaml
maxReplicas: 200                 # Wrong: unbounded by downstream capacity
maxReplicas: 20                  # Right: 20 pods × 10 connections = 200, within the DB budget
behavior.scaleDown.stabilizationWindowSeconds: 300
```

**Rule.** Cap `maxReplicas` from the scarcest downstream resource, stabilise scale-down, and scale on the real signal (RPS, Kafka lag) where you can.

**Proven by:** `HpaCalculatorTest.clampedToMinAndMax`, `HpaCalculatorTest.scaleDownStabilizationUsesTheHighestRecentRecommendation`, `ManifestLintTest.hpaAndPdbProtectAvailability`

### M6. "The jar from `mvn package` is runnable."

**Why it fails.** Without `spring-boot-starter-parent`, nothing binds the Boot `repackage` goal. `pluginManagement` only *configures* plugins, and it applies only to modules that declare the plugin. This repo produced 20 non-runnable jars ("no main manifest attribute") until the plugin was declared in the parent's `<build><plugins>`.

**Rule.** Declare the Boot plugin where it applies to every module, and smoke-test `java -jar` (and the image) in CI, not just `mvn test`.

**Enforced by:** the CI `image` job, which starts the built image and waits for `/actuator/health/readiness` before scanning and pushing. A unit test cannot do this: the jar is repackaged *after* the test phase.

---

## Advanced topics made clear

### A1. Three probes, three questions

| Probe | Question | On failure | Put here |
|---|---|---|---|
| startup | Has the JVM finished booting? | Keep waiting; other probes are off | Generous threshold for slow starts |
| liveness | Is the process irrecoverably stuck? | **Restart** | Internal state only |
| readiness | Can it take traffic *now*? | **Remove from endpoints** | Critical dependencies, warm-up, draining |

**Proven by:** `ProbesTest.healthyPodIsLiveAndReady`, `ProbesTest.appCanTakeItselfOutOfRotationOrDeclareItselfBroken`

### A2. HPA maths

```
desired = ceil(current × currentMetric / target)
  skip if within ±10% (tolerance) · clamp to [min, max] · scale down to the HIGHEST recommendation of the last 5 min
4 pods at 90% CPU, target 60% → ceil(4 × 90/60) = 6
```

**Proven by:** `HpaCalculatorTest.scalesProportionallyToTheMetricRatio`, `HpaCalculatorTest.toleranceBandAvoidsNoise`

### A3. Why layered, multi-stage images

The build stage holds the JDK, Maven and sources. The runtime stage holds only a JRE and the extracted layers, ordered from least to most frequently changing: dependencies, then loader, then snapshots, then the application. A code change then pushes only the small application layer. The runtime runs as a non-root UID with a read-only root filesystem and a writable `/tmp`.

---

## Takeaway

1. Liveness checks the process, readiness checks dependencies.
2. Use a preStop delay plus graceful drain, all within the grace period.
3. Heap is a percentage of the limit. Use memory limits, but avoid CPU limits for JVMs.
4. Cap replicas by downstream capacity.
5. Smoke-test the real jar and image, not just the tests.
