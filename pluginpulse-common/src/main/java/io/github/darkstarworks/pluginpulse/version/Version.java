package io.github.darkstarworks.pluginpulse.version;

import java.util.Arrays;
import java.util.Locale;

/**
 * A parsed plugin version: numeric dot-separated segments plus an optional
 * pre-release suffix ({@code 1.2.0-beta1 < 1.2.0}).
 *
 * <p>A distribution "track" suffix (e.g. {@code 1.7.3-mc26}) is stripped before
 * parsing when the track is supplied, so both tracks of the same release compare
 * as equal. Anything after the first {@code -} that is not the track is treated
 * as a pre-release identifier.</p>
 */
public final class Version implements Comparable<Version> {

    private final int[] segments;
    private final String prerelease; // null for a full release
    private final String raw;

    private Version(int[] segments, String prerelease, String raw) {
        this.segments = segments;
        this.prerelease = prerelease;
        this.raw = raw;
    }

    /** Parse without any track handling. */
    public static Version parse(String raw) {
        return parse(raw, null);
    }

    /**
     * Parse a version string, tolerating a leading {@code v}/{@code V} and an
     * optional {@code -<track>} suffix which is removed before comparison.
     */
    public static Version parse(String raw, String track) {
        String safeRaw = raw == null ? "" : raw;
        String s = safeRaw.trim();
        if (!s.isEmpty() && (s.charAt(0) == 'v' || s.charAt(0) == 'V')
                && s.length() > 1 && Character.isDigit(s.charAt(1))) {
            s = s.substring(1);
        }
        // Strip SemVer build metadata (+build.123) when it appears in the core or tail.
        int plus = s.indexOf('+');
        if (plus >= 0) {
            s = s.substring(0, plus);
        }
        if (track != null && !track.isBlank()) {
            String suffix = "-" + track.toLowerCase(Locale.ROOT);
            if (s.toLowerCase(Locale.ROOT).endsWith(suffix)) {
                s = s.substring(0, s.length() - suffix.length());
            }
        }
        String pre = null;
        int dash = s.indexOf('-');
        if (dash >= 0) {
            String after = s.substring(dash + 1);
            pre = after.isEmpty() ? null : after;
            s = s.substring(0, dash);
        }
        String[] parts = s.split("\\.");
        int[] seg = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            seg[i] = parseIntSafe(parts[i]);
        }
        return new Version(seg, pre, safeRaw);
    }

    private static int parseIntSafe(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            // Salvage a leading numeric run ("2rc1" -> 2), otherwise 0.
            int i = 0;
            while (i < s.length() && Character.isDigit(s.charAt(i))) i++;
            if (i == 0) return 0;
            try {
                return Integer.parseInt(s.substring(0, i));
            } catch (NumberFormatException e2) {
                return 0;
            }
        }
    }

    public boolean isNewerThan(Version other) {
        return compareTo(other) > 0;
    }

    public boolean isPrerelease() {
        return prerelease != null;
    }

    public String raw() {
        return raw;
    }

    @Override
    public int compareTo(Version o) {
        int len = Math.max(segments.length, o.segments.length);
        for (int i = 0; i < len; i++) {
            int a = i < segments.length ? segments[i] : 0;
            int b = i < o.segments.length ? o.segments[i] : 0;
            if (a != b) return Integer.compare(a, b);
        }
        if (prerelease == null && o.prerelease == null) return 0;
        if (prerelease == null) return 1;   // release > pre-release
        if (o.prerelease == null) return -1;
        return comparePrerelease(prerelease, o.prerelease);
    }

    /**
     * Compare pre-release identifiers with embedded numbers ordered numerically,
     * so {@code beta2 < beta10} and {@code SNAPSHOT-999 < SNAPSHOT-1000} (Jenkins
     * build numbers land here). Both strings are walked as alternating runs of
     * digits and non-digits: digit runs compare as numbers, other runs compare
     * case-insensitively, and when one string is a prefix of the other the longer
     * one wins ({@code alpha < alpha.1}, matching SemVer).
     */
    static int comparePrerelease(String a, String b) {
        int i = 0, j = 0;
        while (i < a.length() && j < b.length()) {
            if (Character.isDigit(a.charAt(i)) && Character.isDigit(b.charAt(j))) {
                int is = i, js = j;
                while (i < a.length() && Character.isDigit(a.charAt(i))) i++;
                while (j < b.length() && Character.isDigit(b.charAt(j))) j++;
                int cmp = compareDigitRuns(a.substring(is, i), b.substring(js, j));
                if (cmp != 0) return cmp;
            } else {
                int cmp = Character.compare(Character.toLowerCase(a.charAt(i)), Character.toLowerCase(b.charAt(j)));
                if (cmp != 0) return cmp;
                i++;
                j++;
            }
        }
        return Integer.compare(a.length() - i, b.length() - j);
    }

    /** Numeric comparison of two all-digit strings of any length. */
    private static int compareDigitRuns(String a, String b) {
        String sa = stripLeadingZeros(a);
        String sb = stripLeadingZeros(b);
        if (sa.length() != sb.length()) return Integer.compare(sa.length(), sb.length());
        return sa.compareTo(sb);
    }

    private static String stripLeadingZeros(String s) {
        int i = 0;
        while (i < s.length() - 1 && s.charAt(i) == '0') i++;
        return s.substring(i);
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof Version v && compareTo(v) == 0;
    }

    @Override
    public int hashCode() {
        int end = segments.length;
        while (end > 0 && segments[end - 1] == 0) end--;
        int result = 1;
        for (int i = 0; i < end; i++) {
            result = 31 * result + segments[i];
        }
        return result;
    }

    @Override
    public String toString() {
        return raw;
    }
}
