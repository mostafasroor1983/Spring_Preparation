package com.fintech.cicd.p01_versioning;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SemanticVersionTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "feat(api)!: drop v1 endpoints | BREAKING",
            "fix: rounding\\n\\nBREAKING CHANGE: fee field renamed | BREAKING",   // \\n is turned into a newline below
            "feat: instant payments | FEATURE",
            "fix(ledger): scale | FIX",
            "chore: bump deps | FIX"})
    void classifiesConventionalCommits(String msg, SemanticVersion.Change expected) {
        assertThat(SemanticVersion.classify(msg.replace("\\n", "\n"))).isEqualTo(expected);
    }

    @Test
    void bumpsAndPrints() {
        SemanticVersion v = SemanticVersion.parse("v1.4.2");
        assertThat(v.bump(SemanticVersion.Change.FIX)).hasToString("1.4.3");
        assertThat(v.bump(SemanticVersion.Change.FEATURE)).hasToString("1.5.0");
        assertThat(v.bump(SemanticVersion.Change.BREAKING)).hasToString("2.0.0");
        assertThat(SemanticVersion.parse("1.0.0-rc.1")).hasToString("1.0.0-rc.1");
    }

    @Test
    void ordersAccordingToSemverIncludingPreReleases() {
        List<SemanticVersion> sorted = Stream.of("1.10.0", "1.2.0", "1.0.0", "1.0.0-rc.1", "1.0.0-alpha", "2.0.0", "1.2.1")
                .map(SemanticVersion::parse).sorted().toList();
        assertThat(sorted).extracting(Object::toString)
                .containsExactly("1.0.0-alpha", "1.0.0-rc.1", "1.0.0", "1.2.0", "1.2.1", "1.10.0", "2.0.0"); // numeric, not lexical
        assertThat(SemanticVersion.parse("1.0.0").compareTo(SemanticVersion.parse("1.0.0"))).isZero();
        assertThat(SemanticVersion.parse("1.0.0-rc.1").compareTo(SemanticVersion.parse("1.0.0"))).isNegative();
    }

    @Test
    void rejectsGarbage() {
        assertThatThrownBy(() -> SemanticVersion.parse("1.0")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SemanticVersion.parse("latest")).isInstanceOf(IllegalArgumentException.class);
    }
}
