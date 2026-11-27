/**
 * <b>02 Graceful shutdown</b> (16-docker-k8s, stage: Core).
 *
 * <p>Introduces: in-flight draining, preStop + grace period timing.</p>
 * <p>Builds on (code): none. Builds on (concept): p01_health (readiness flips to refusing traffic during shutdown).</p>
 * <p>Used by: none.</p>
 * <p>Checkpoint: GracefulShutdownTest green; ManifestLintTest timing checks green.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 16-docker-k8s/STUDY-ORDER.md.</p>
 */
package com.fintech.platform.p02_shutdown;
