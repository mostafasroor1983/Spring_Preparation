package com.fintech.cicd;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Architecture fitness function for the dependency-ordered package convention (see STUDY-ROADMAP.md).
 *
 * <p>For every module: packages below the module root are named {@code pNN_topic} at every level, numbered 01..N without
 * gaps, and every code dependency between them points to a lower number. Because every edge points backwards, the
 * numbering is a topological order and a package cycle cannot be introduced without failing this test. Nothing may
 * depend on the module root (entry point and wiring) or on an ancestor package.</p>
 *
 * <p>Concept prerequisites, stages and checkpoints are validated by {@code tools/study-order/generate.py --check} in CI.</p>
 */
class PackageDagTest {

    private static final Path REPO = Path.of("..");
    private static final Pattern NUMBERED = Pattern.compile("p(\\d{2})_[a-z0-9_]+");
    private static final Pattern PACKAGE = Pattern.compile("^package\\s+([\\w.]+);", Pattern.MULTILINE);
    private static final Pattern REFERENCE = Pattern.compile("\\bcom\\.fintech\\.[\\w.]+");

    record Module(String name, String base, Map<String, Set<String>> edges, Set<String> packages) {}

    @Test
    void everyModulePackageGraphIsNumberedInDependencyOrder() {
        List<String> violations = new ArrayList<>();
        List<Module> modules = modules();
        assertThat(modules).hasSize(21);
        for (Module m : modules) violations.addAll(violations(m));
        assertThat(violations).as("dependency-order violations").isEmpty();
    }

    @Test
    void everyNumberedPackageIsDocumentedInItsStudyOrder() throws IOException {
        for (Module m : modules()) {
            Path doc = REPO.resolve(m.name()).resolve("STUDY-ORDER.md");
            assertThat(doc).as(m.name() + " needs STUDY-ORDER.md (run tools/study-order/generate.py)").exists();
            String text = Files.readString(doc);
            for (String p : m.packages()) {
                if (!p.isEmpty()) assertThat(text).as(m.name() + "/STUDY-ORDER.md lists " + p).contains("`" + p + "`");
            }
        }
    }

    // ---- the checker must actually catch violations (a fitness function that cannot fail proves nothing)

    @Test
    void checkerRejectsForwardEdgesRootEdgesAncestorEdgesGapsAndUnnumberedPackages() {
        assertThat(violations(module(Map.of("p02_b", Set.of("p01_a")), "p01_a", "p02_b"))).isEmpty();
        assertThat(violations(module(Map.of("p01_a", Set.of("p02_b")), "p01_a", "p02_b"))).singleElement().asString().contains("points forward");
        assertThat(violations(module(Map.of("p01_a", Set.of("")), "p01_a"))).singleElement().asString().contains("module root");
        assertThat(violations(module(Map.of("p01_a.p01_x", Set.of("p01_a")), "p01_a", "p01_a.p01_x"))).singleElement().asString().contains("ancestor");
        assertThat(violations(module(Map.of(), "p01_a", "p03_c"))).singleElement().asString().contains("without gaps");
        assertThat(violations(module(Map.of(), "p01_a", "util"))).anyMatch(v -> v.contains("not dependency-numbered"));
        // nested: 02.05 may use 02.03 and 01, but 01 may not use 02.01
        assertThat(violations(module(Map.of("p02_b.p02_y", Set.of("p02_b.p01_x", "p01_a")), "p01_a", "p02_b", "p02_b.p01_x", "p02_b.p02_y"))).isEmpty();
        assertThat(violations(module(Map.of("p01_a", Set.of("p02_b.p01_x")), "p01_a", "p02_b", "p02_b.p01_x"))).singleElement().asString().contains("points forward");
    }

    private static Module module(Map<String, Set<String>> edges, String... packages) {
        return new Module("test", "com.example", edges, new TreeSet<>(Arrays.asList(packages)));
    }

    // ---- rules

    static List<String> violations(Module m) {
        List<String> out = new ArrayList<>();
        Map<String, List<Integer>> siblings = new TreeMap<>();
        for (String p : m.packages()) {
            if (p.isEmpty()) continue;
            if (!Arrays.stream(p.split("\\.")).allMatch(s -> NUMBERED.matcher(s).matches())) {
                out.add(m.name() + ": package " + p + " is not dependency-numbered (pNN_topic at every level)");
                continue;
            }
            List<Integer> path = numbers(p);
            siblings.computeIfAbsent(p.contains(".") ? p.substring(0, p.lastIndexOf('.')) : "", k -> new ArrayList<>()).add(path.get(path.size() - 1));
        }
        siblings.forEach((parent, nums) -> {
            List<Integer> sorted = nums.stream().sorted().toList();
            List<Integer> expected = Stream.iterate(1, i -> i + 1).limit(nums.size()).toList();
            if (!sorted.equals(expected))
                out.add(m.name() + ": numbering under " + (parent.isEmpty() ? "module root" : parent) + " must be 01.." + nums.size() + " without gaps, got " + sorted);
        });
        m.edges().forEach((from, tos) -> {
            if (from.isEmpty() || !isNumbered(from)) return;                 // the root may use everything
            for (String to : tos) {
                if (to.isEmpty()) { out.add(m.name() + ": " + from + " depends on the module root"); continue; }
                if (!isNumbered(to)) continue;                               // reported above
                List<Integer> a = numbers(from), b = numbers(to);
                if (a.size() > b.size() && a.subList(0, b.size()).equals(b)) { out.add(m.name() + ": " + from + " depends on its ancestor " + to); continue; }
                int i = 0;
                while (i < Math.min(a.size(), b.size()) && a.get(i).equals(b.get(i))) i++;
                if (i < Math.min(a.size(), b.size()) && b.get(i) >= a.get(i))
                    out.add(m.name() + ": " + from + " -> " + to + " points forward (a prerequisite must have a lower number)");
            }
        });
        return out;
    }

    private static boolean isNumbered(String p) {
        return Arrays.stream(p.split("\\.")).allMatch(s -> NUMBERED.matcher(s).matches());
    }

    private static List<Integer> numbers(String p) {
        List<Integer> out = new ArrayList<>();
        for (String s : p.split("\\.")) {
            Matcher m = NUMBERED.matcher(s);
            if (m.matches()) out.add(Integer.parseInt(m.group(1)));
        }
        return out;
    }

    // ---- extraction (same algorithm as tools/study-order/generate.py)

    static List<Module> modules() {
        try (Stream<Path> dirs = Files.list(REPO)) {
            return dirs.filter(d -> d.getFileName().toString().matches("\\d\\d-.+") && Files.isDirectory(d.resolve("src/main/java")))
                    .sorted().map(PackageDagTest::module).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Module module(Path dir) {
        Map<Path, String> source = new TreeMap<>();
        try (Stream<Path> files = Files.walk(dir.resolve("src/main/java"))) {
            for (Path f : files.filter(f -> f.toString().endsWith(".java")).toList()) source.put(f, Files.readString(f));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Map<Path, String> pkgOf = new HashMap<>();
        source.forEach((f, t) -> { Matcher m = PACKAGE.matcher(t); if (m.find()) pkgOf.put(f, m.group(1)); });
        String base = pkgOf.values().stream().min(Comparator.comparingInt(String::length)).orElseThrow();
        while (!allUnder(pkgOf.values(), base)) base = base.substring(0, base.lastIndexOf('.'));
        String root = base;
        Map<String, String> classes = new HashMap<>();                       // FQN -> relative package
        Set<String> packages = new TreeSet<>();
        pkgOf.forEach((f, p) -> {
            String rel = p.equals(root) ? "" : p.substring(root.length() + 1);
            packages.add(rel);
            String cls = f.getFileName().toString().replace(".java", "");
            if (!cls.equals("package-info")) classes.put(p + "." + cls, rel);
        });
        Map<String, String> pkgs = packages.stream().collect(Collectors.toMap(r -> r.isEmpty() ? root : root + "." + r, r -> r));
        Map<String, Set<String>> edges = new TreeMap<>();
        source.forEach((f, t) -> {
            String from = pkgOf.get(f).equals(root) ? "" : pkgOf.get(f).substring(root.length() + 1);
            Matcher m = REFERENCE.matcher(t.substring(PACKAGE.matcher(t).results().findFirst().orElseThrow().end()));
            while (m.find()) {
                String[] segs = m.group().split("\\.");
                for (int i = segs.length; i > 2; i--) {
                    String head = String.join(".", Arrays.copyOf(segs, i));
                    String target = classes.containsKey(head) ? classes.get(head) : pkgs.get(head);
                    if (target != null) {
                        if (!target.equals(from)) edges.computeIfAbsent(from, k -> new TreeSet<>()).add(target);
                        break;
                    }
                }
            }
        });
        return new Module(dir.getFileName().toString(), root, edges, packages);
    }

    private static boolean allUnder(Collection<String> pkgs, String base) {
        return pkgs.stream().allMatch(p -> p.equals(base) || p.startsWith(base + "."));
    }
}
