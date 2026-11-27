package com.fintech.cicd;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The pipeline is code too: assert its safety properties so a refactor cannot silently weaken them. */
class WorkflowLintTest {

    @SuppressWarnings("unchecked")
    static Map<String, Object> workflow() throws Exception {
        return new Yaml().load(Files.readString(Path.of("../.github/workflows/ci.yml")));
    }

    @Test
    @SuppressWarnings("unchecked")
    void pipelineHasTheExpectedGatesAndOrdering() throws Exception {
        Map<String, Object> wf = workflow();
        Map<String, Map<String, Object>> jobs = (Map<String, Map<String, Object>>) wf.get("jobs");
        assertThat(jobs).containsKeys("build-and-test", "integration-docker", "gateway", "image", "deploy-staging", "deploy-production");
        assertThat((List<String>) jobs.get("image").get("needs")).contains("integration-docker", "gateway");
        assertThat(jobs.get("deploy-production").get("needs")).isEqualTo("deploy-staging");
        assertThat(jobs.get("deploy-production").get("environment")).isEqualTo("production"); // protected env => approvals

        String all = Files.readString(Path.of("../.github/workflows/ci.yml"));
        assertThat(all).contains("-Ptestcontainers").contains("-Pgateway").contains("cache: maven");
        assertThat(all).contains("trivy").contains("exit-code: '1'");                         // scan blocks the release
        assertThat(all).contains("id-token: write");                                          // OIDC, not static cloud keys
        assertThat(((Map<String, Object>) wf.get("permissions")).get("contents")).isEqualTo("read");
    }

    @Test
    @SuppressWarnings("unchecked")
    void everyJobHasPinnedActionVersionsAndNoInlineSecrets() throws Exception {
        String all = Files.readString(Path.of("../.github/workflows/ci.yml"));
        all.lines().filter(l -> l.trim().startsWith("- uses:") || l.trim().startsWith("uses:"))
                // A tag can be moved to malicious code; a full commit SHA cannot (supply-chain hardening).
                .forEach(l -> assertThat(l).as("action must be pinned to a full commit SHA: " + l).containsPattern("@[0-9a-f]{40}(\\s|$)"));
        assertThat(all).doesNotContainPattern("(?i)(aws_secret_access_key|password)\\s*:\\s*['\"]?[A-Za-z0-9/+]{8,}");
        Map<String, Map<String, Object>> jobs = (Map<String, Map<String, Object>>) workflow().get("jobs");
        Map<String, Object> matrix = (Map<String, Object>) ((Map<String, Object>) jobs.get("build-and-test").get("strategy")).get("matrix");
        assertThat((List<String>) matrix.get("java")).contains("17");
    }
}
