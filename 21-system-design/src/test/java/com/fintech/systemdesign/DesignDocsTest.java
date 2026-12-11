package com.fintech.systemdesign;

import com.fintech.systemdesign.p01_capacity.CapacityEstimator;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.w3c.dom.Document;

import javax.xml.parsers.DocumentBuilderFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** Keeps the ten design documents honest: structure, diagrams and every estimate are machine-checked. */
class DesignDocsTest {

    static final Path DESIGNS = Path.of("designs"), DIAGRAMS = Path.of("diagrams");
    static final List<String> RESHADED = List.of(
            "## R - Requirements", "## E - Estimation", "## S - Storage schema", "## H - High-level design",
            "## A - APIs", "## D - Detailed design", "## E - Evaluation", "## D - Distinctive component");
    static final Pattern CAPACITY = Pattern.compile(
            "<!-- capacity: daily=(\\d+) peakFactor=([\\d.]+) recordBytes=(\\d+) years=(\\d+) replication=(\\d+) latency=([\\d.]+) -->");

    static Stream<Path> docs() throws Exception {
        return Files.list(DESIGNS).filter(p -> p.toString().endsWith(".md")).sorted();
    }

    @Test
    void thereAreTenDesignsAndTenDiagrams() throws Exception {
        assertThat(docs().count()).isEqualTo(10);
        try (var s = Files.list(DIAGRAMS)) { assertThat(s.filter(p -> p.toString().endsWith(".svg")).count()).isEqualTo(10); }
        String readme = Files.readString(Path.of("README.md"));
        docs().forEach(d -> assertThat(readme).contains("designs/" + d.getFileName()));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("docs")
    void followsReshadedInOrder(Path doc) throws Exception {
        String md = Files.readString(doc);
        int last = -1;
        for (String heading : RESHADED) {
            int at = md.indexOf(heading, last + 1);
            assertThat(at).as(doc + " missing or out of order: " + heading).isGreaterThan(last);
            last = at;
        }
        assertThat(md.split("\n## D - Detailed design")[1].split("\n## ")[0].lines().filter(l -> l.startsWith("- ")).count())
                .as("detailed design depth").isGreaterThanOrEqualTo(4);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("docs")
    void estimatesMatchTheCapacityFormula(Path doc) throws Exception {
        String md = Files.readString(doc);
        Matcher m = CAPACITY.matcher(md);
        assertThat(m.find()).as("capacity spec comment in " + doc).isTrue();
        var spec = new CapacityEstimator.Spec(Long.parseLong(m.group(1)), Double.parseDouble(m.group(2)),
                Long.parseLong(m.group(3)), Integer.parseInt(m.group(4)), Integer.parseInt(m.group(5)));
        var e = CapacityEstimator.estimate(spec);
        assertThat(md).contains("| Average TPS | " + e.avgTpsText() + " |")
                .contains("| Peak TPS | " + e.peakTpsText() + " |")
                .contains("| Storage | " + e.storageText() + " |")
                .contains("| Peak write bandwidth | " + e.writeText() + " |")
                .contains(String.format(Locale.ROOT, "| In-flight requests at peak | %,d |",
                        CapacityEstimator.concurrency(e.peakTps(), Double.parseDouble(m.group(6)))));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("docs")
    void diagramIsReferencedWellFormedAndAccessible(Path doc) throws Exception {
        String md = Files.readString(doc);
        String name = doc.getFileName().toString().replace(".md", ".svg");
        assertThat(md).contains("](../diagrams/" + name + ")");
        Path svg = DIAGRAMS.resolve(name);
        var f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(true);
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);   // XXE-safe parsing
        Document xml = f.newDocumentBuilder().parse(svg.toFile());
        var root = xml.getDocumentElement();
        assertThat(root.getLocalName()).isEqualTo("svg");
        assertThat(root.getAttribute("viewBox")).isNotBlank();
        assertThat(xml.getElementsByTagNameNS("http://www.w3.org/2000/svg", "title").getLength()).isEqualTo(1);
        assertThat(xml.getElementsByTagNameNS("http://www.w3.org/2000/svg", "rect").getLength()).isGreaterThan(8);
        assertThat(xml.getElementsByTagNameNS("http://www.w3.org/2000/svg", "line").getLength()).isGreaterThanOrEqualTo(5);
    }

    // ---- content regression: the hard parts each design is known for must survive regeneration

    private static String design(String file) throws Exception {
        return java.nio.file.Files.readString(DESIGNS.resolve(file)).toLowerCase();
    }

    @Test
    void paymentsGatewayDesignHandlesUnknownOutcomes() throws Exception {
        String d = design("01-payments-gateway.md");
        assertThat(d).contains("unknown outcome").contains("status inquiry").contains("idempotency key");
    }

    @Test
    void ledgerAndLockingDesignsStripeHotAccountsAndFenceLocks() throws Exception {
        assertThat(design("04-ledger.md")).contains("sub-account").contains("striping");
        assertThat(design("07-distributed-locking.md")).contains("single-writer").contains("fencing");
    }

    @Test
    void cardAuthorizationDesignModelsHoldsAndStandIn() throws Exception {
        assertThat(design("09-card-authorization.md")).contains("hold").contains("stand-in");
    }
}
