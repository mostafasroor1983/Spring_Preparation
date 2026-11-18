package com.fintech.platform;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Policy-as-test for the manifests and Dockerfile (what OPA/Kyverno/conftest/hadolint would enforce in CI).
 * Catches the classic production mistakes before they ship.
 */
class ManifestLintTest {

    static final Path K8S = Path.of("k8s"), DOCKERFILE = Path.of("docker/Dockerfile");

    @SuppressWarnings("unchecked")
    static Map<String, Object> doc(String file, String kind) throws IOException {
        for (Object o : new Yaml().loadAll(Files.readString(K8S.resolve(file)))) {
            Map<String, Object> m = (Map<String, Object>) o;
            if (kind.equals(m.get("kind"))) return m;
        }
        throw new AssertionError(kind + " not found in " + file);
    }

    @SuppressWarnings("unchecked")
    static <T> T at(Object root, String... path) {
        Object cur = root;
        for (String p : path) {
            if (cur instanceof List<?> l) cur = l.get(Integer.parseInt(p));
            else cur = ((Map<String, Object>) cur).get(p);
            if (cur == null) return null;
        }
        return (T) cur;
    }

    @Test
    void deploymentHasAllThreeProbesPointingAtTheActuatorGroups() throws IOException {
        var c = at(doc("deployment.yaml", "Deployment"), "spec", "template", "spec", "containers", "0");
        assertThat((String) at(c, "livenessProbe", "httpGet", "path")).isEqualTo("/actuator/health/liveness");
        assertThat((String) at(c, "readinessProbe", "httpGet", "path")).isEqualTo("/actuator/health/readiness");
        assertThat((String) at(c, "startupProbe", "httpGet", "path")).isEqualTo("/actuator/health/liveness");
        int startupBudget = (Integer) at(c, "startupProbe", "periodSeconds") * (Integer) at(c, "startupProbe", "failureThreshold");
        assertThat(startupBudget).isGreaterThanOrEqualTo(60);   // a JVM must not be killed while still starting
    }

    @Test
    void resourcesSecurityAndImageHygiene() throws IOException {
        var d = doc("deployment.yaml", "Deployment");
        var c = at(d, "spec", "template", "spec", "containers", "0");
        assertThat((Object) at(c, "resources", "requests", "cpu")).isNotNull();
        assertThat((Object) at(c, "resources", "requests", "memory")).isEqualTo(at(c, "resources", "limits", "memory"));
        assertThat((String) at(c, "image")).doesNotEndWith(":latest").contains(":");
        assertThat((Boolean) at(d, "spec", "template", "spec", "securityContext", "runAsNonRoot")).isTrue();
        assertThat((Boolean) at(c, "securityContext", "allowPrivilegeEscalation")).isFalse();
        assertThat((Boolean) at(c, "securityContext", "readOnlyRootFilesystem")).isTrue();
        assertThat(Files.readString(K8S.resolve("deployment.yaml"))).doesNotContainPattern("(?i)password:\\s*\\S+\\s*$");
        assertThat((Integer) at(d, "spec", "strategy", "rollingUpdate", "maxUnavailable")).isZero();
    }

    @Test
    void shutdownTimingsAreConsistent() throws IOException {
        var spec = at(doc("deployment.yaml", "Deployment"), "spec", "template", "spec");
        int grace = (Integer) at(spec, "terminationGracePeriodSeconds");
        List<String> preStop = at(spec, "containers", "0", "lifecycle", "preStop", "exec", "command");
        int preStopSleep = Integer.parseInt(preStop.get(2).replaceAll("\\D", ""));
        int springPhase = 25; // spring.lifecycle.timeout-per-shutdown-phase in application.yml
        assertThat(preStopSleep + springPhase).isLessThanOrEqualTo(grace);   // otherwise SIGKILL cuts graceful shutdown
    }

    @Test
    void hpaAndPdbProtectAvailability() throws IOException {
        var hpa = doc("hpa.yaml", "HorizontalPodAutoscaler");
        int min = at(hpa, "spec", "minReplicas"), max = at(hpa, "spec", "maxReplicas");
        int pdbMin = at(doc("pdb.yaml", "PodDisruptionBudget"), "spec", "minAvailable");
        assertThat(min).isGreaterThanOrEqualTo(2);
        assertThat(pdbMin).isLessThan(min);                 // PDB must allow at least one disruption or drains block forever
        assertThat(max).isGreaterThan(min);
        assertThat((Integer) at(hpa, "spec", "behavior", "scaleDown", "stabilizationWindowSeconds")).isGreaterThanOrEqualTo(60);
    }

    @Test
    void dockerfileIsMultiStageNonRootAndContainerAware() throws IOException {
        String df = Files.readString(DOCKERFILE);
        assertThat(df.lines().filter(l -> l.startsWith("FROM ")).count()).isGreaterThanOrEqualTo(2);
        assertThat(df).contains("-jre").contains("USER 10001").contains("MaxRAMPercentage").contains("ExitOnOutOfMemoryError");
        List<String> violations = new ArrayList<>();
        df.lines().filter(l -> l.startsWith("FROM ") && l.contains(":latest")).forEach(violations::add);
        df.lines().filter(l -> l.matches("(?i).*(password|secret|token)\\s*=.*")).forEach(violations::add);
        assertThat(violations).isEmpty();
    }
}
