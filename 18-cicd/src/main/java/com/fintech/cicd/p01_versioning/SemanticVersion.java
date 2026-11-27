package com.fintech.cicd.p01_versioning;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** SemVer 2.0 subset used by the release job to compute the next version from commit types. */
public record SemanticVersion(int major, int minor, int patch, String preRelease) implements Comparable<SemanticVersion> {

    private static final Pattern P = Pattern.compile("^v?(\\d+)\\.(\\d+)\\.(\\d+)(?:-([0-9A-Za-z.-]+))?$");

    public enum Change { BREAKING, FEATURE, FIX }

    public static SemanticVersion parse(String s) {
        Matcher m = P.matcher(s);
        if (!m.matches()) throw new IllegalArgumentException("not a semantic version: " + s);
        return new SemanticVersion(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)), m.group(4));
    }

    /** Conventional commits: "feat!:"/BREAKING CHANGE -> major, "feat:" -> minor, anything else -> patch. */
    public static Change classify(String commitMessage) {
        String header = commitMessage.lines().findFirst().orElse("");
        if (header.matches("^\\w+(\\(.+\\))?!:.*") || commitMessage.contains("BREAKING CHANGE")) return Change.BREAKING;
        if (header.startsWith("feat")) return Change.FEATURE;
        return Change.FIX;
    }

    public SemanticVersion bump(Change change) {
        return switch (change) {
            case BREAKING -> new SemanticVersion(major + 1, 0, 0, null);
            case FEATURE -> new SemanticVersion(major, minor + 1, 0, null);
            case FIX -> new SemanticVersion(major, minor, patch + 1, null);
        };
    }

    @Override
    public int compareTo(SemanticVersion o) {
        int c = Integer.compare(major, o.major);
        if (c == 0) c = Integer.compare(minor, o.minor);
        if (c == 0) c = Integer.compare(patch, o.patch);
        if (c == 0) {
            if (preRelease == null && o.preRelease != null) return 1;        // 1.0.0 > 1.0.0-rc.1
            if (preRelease != null && o.preRelease == null) return -1;
            if (preRelease != null) c = preRelease.compareTo(o.preRelease);
        }
        return c;
    }

    @Override
    public String toString() {
        return major + "." + minor + "." + patch + (preRelease == null ? "" : "-" + preRelease);
    }
}
